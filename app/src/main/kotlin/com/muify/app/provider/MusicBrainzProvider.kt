package com.muify.app.provider

import com.muify.app.model.AlbumProfile
import com.muify.app.model.ArtistProfile
import com.muify.app.model.DiscographyRelease
import com.muify.app.model.TrackEnrichment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.Locale
import kotlin.math.abs

/**
 * MusicBrainz Web Service v2 metadata provider (recordings, release groups, artists, genres and
 * Cover Art Archive URL derivation). Keyless; paced at >= 1.1 s between requests per MusicBrainz
 * policy, with Retry-After/backoff handling in [ProviderHttp]. All public methods return null on
 * failure and never throw (except coroutine cancellation).
 *
 * Verified field paths (Dec 2026):
 * - `/isrc/{isrc}?fmt=json&inc=artist-credits+isrcs` → `recordings[].{id,title,length,first-release-date,artist-credit}`
 * - `/recording?query=...&inc=artist-credits+releases+isrcs+genres+tags` → `recordings[]` (releases[].release-group)
 * - `/recording/{mbid}?fmt=json&inc=artist-credits+releases+release-groups+isrcs+genres+tags` →
 *   `length`, `genres[].name`, `tags[].name`, `isrcs[]`, `releases[].{title,date,status,release-group}`
 * - `/release-group?query=...&fmt=json&limit=5&inc=artist-credits+genres+tags` → `release-groups[]`
 * - `/release-group/{mbid}?fmt=json&inc=artist-credits+genres+tags` → genres/tags/title/primary-type...
 * - `/release?release-group={mbid}&inc=labels+media` → `releases[].{label-info[].label.name, media[].track-count, date, status}`
 * - `/artist?query=artist:"name"&fmt=json&limit=5` → `artists[].{id,name,score,type,disambiguation}`
 * - `/artist/{mbid}?fmt=json&inc=genres+tags+url-rels+artist-rels+aliases` → genres/tags/relations/aliases/life-span
 * - `/release-group?artist={mbid}&fmt=json&limit=100&offset=0&inc=genres+tags` → `release-groups[]`, `release-group-count`
 */
class MusicBrainzProvider(
    client: OkHttpClient,
    io: CoroutineDispatcher = Dispatchers.IO,
) : MetadataProvider {
    override val descriptor: ProviderDescriptor = ProviderCatalog.MUSICBRAINZ

    private val http = ProviderHttp(client, io, minIntervalMs = MIN_INTERVAL_MS)

    override suspend fun enrichTrack(query: TrackQuery): TrackEnrichment? = safeProviderCall {
        enrichTrackInternal(query)
    }

    override suspend fun enrichAlbum(query: AlbumQuery): AlbumProfile? = safeProviderCall {
        enrichAlbumInternal(query)
    }

    override suspend fun enrichArtist(query: ArtistQuery): ArtistProfile? = safeProviderCall {
        enrichArtistInternal(query)
    }

    override suspend fun searchCatalog(query: String, limit: Int): CatalogSearchResult = safeProviderCall {
        searchCatalogInternal(query, limit)
    } ?: CatalogSearchResult()

    override suspend fun fetchAlbumTracklist(album: CatalogAlbum): CatalogAlbum? = safeProviderCall {
        fetchAlbumTracklistInternal(album)
    }

    override suspend fun fetchArtistCatalog(artist: CatalogArtist): CatalogArtist? = safeProviderCall {
        fetchArtistCatalogInternal(artist)
    }

    override suspend fun healthCheck(): ProviderHealth {
        val started = System.nanoTime()
        return try {
            val json = http.getJson(mbUrl("artist/$HEALTH_ARTIST_MBID", listOf("fmt" to "json")))?.asObj()
            val latency = (System.nanoTime() - started) / 1_000_000L
            val name = json?.str("name")
            if (name != null) {
                ProviderHealth(true, "MusicBrainz responded for $name.", latency)
            } else {
                ProviderHealth(false, "MusicBrainz lookup failed (offline or rate-limited).", latency)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            ProviderHealth(false, e.message ?: "MusicBrainz health check failed.", (System.nanoTime() - started) / 1_000_000L)
        }
    }

    // --------------------------------------------------------------------------------------------
    // Track enrichment
    // --------------------------------------------------------------------------------------------

    private suspend fun enrichTrackInternal(query: TrackQuery): TrackEnrichment? {
        val title = query.title.trim()
        if (title.isEmpty()) return null
        val artist = query.artists.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val queryText = listOf(query.title, query.albumTitle).joinToString(" ")

        var picked: MbPick<MbRecording>? = null
        var fromIsrc = false
        val isrc = query.isrc?.trim()?.takeIf { it.isNotEmpty() }
        if (isrc != null) {
            val root = http.getJson(
                mbUrl("isrc/$isrc", listOf("fmt" to "json", "inc" to "artist-credits+isrcs")),
            )?.asObj()
            val recordings = root?.arr("recordings")?.objects().orEmpty().mapNotNull { parseRecording(it) }
            val fromIsrcPick = pickRecording(recordings, query, fromIsrc = true)
            if (fromIsrcPick != null) {
                picked = fromIsrcPick
                fromIsrc = true
            }
        }
        if (picked == null) {
            val lucene = buildSearchQuery("recording", title, artist)
            if (lucene.isNotEmpty()) {
                val root = http.getJson(recordingSearchUrl(lucene))?.asObj()
                var recordings = root?.arr("recordings")?.objects().orEmpty().mapNotNull { parseRecording(it) }
                if (root != null && recordings.isEmpty()) {
                    // Zero hits on the literal phrase: retry with fully normalised tokens
                    // (handles accents, punctuation and other spelling variants).
                    val fallback = buildNormalizedSearchQuery("recording", title, artist)
                    if (fallback.isNotEmpty() && fallback != lucene) {
                        val alt = http.getJson(recordingSearchUrl(fallback))?.asObj()
                        recordings = alt?.arr("recordings")?.objects().orEmpty().mapNotNull { parseRecording(it) }
                    }
                }
                picked = pickRecording(recordings, query, fromIsrc = false)
            }
        }
        var recording = picked?.value ?: return null

        // The ISRC response is minimal; search results lack genres. Fill from the recording lookup.
        if (fromIsrc || recording.genres.isEmpty() || recording.releases.isEmpty() || recording.isrcs.isEmpty()) {
            val detail = http.getJson(
                mbUrl("recording/${recording.id}", listOf("fmt" to "json", "inc" to RECORDING_LOOKUP_INC)),
            )?.asObj()
            val parsedDetail = detail?.let { parseRecording(it) }
            if (parsedDetail != null) recording = mergeRecording(recording, parsedDetail)
        }

        val confidence = resolutionConfidence(recording, query, queryText)
        val (chosenRelease, releaseGroup) = chooseRelease(recording, query.albumTitle)
        val albumTitle = (chosenRelease?.title ?: releaseGroup?.title)?.trim()?.takeIf { it.isNotEmpty() }
        val albumType = classifyAlbumType(releaseGroup?.primaryType, releaseGroup?.secondaryTypes.orEmpty())
        val releaseDate = recording.firstReleaseDate
            ?: normalizeIsoDate(releaseGroup?.firstReleaseDate)
            ?: normalizeIsoDate(chosenRelease?.date)
        val year = parseYear(releaseDate)
        val (trackNumber, discNumber) = findTrackPosition(recording, chosenRelease)
        val label = chosenRelease?.label ?: recording.releases.firstNotNullOfOrNull { it.label }
        val genres = dedupeNames(recording.genres + releaseGroup?.genres.orEmpty(), MAX_GENRES)
        val tags = dedupeNames(recording.tags + releaseGroup?.tags.orEmpty(), MAX_TAGS)
        val coverUrl = coverArtArchiveUrl(releaseGroup?.id)
        val sources = buildList {
            add("musicbrainz")
            if (coverUrl != null) add("cover_art_archive")
        }
        return TrackEnrichment(
            trackId = query.trackId,
            albumTitle = albumTitle,
            durationMs = recording.lengthMs.takeIf { it > 0L },
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = year,
            releaseDate = releaseDate,
            albumType = albumType,
            isrc = recording.isrcs.firstOrNull() ?: isrc,
            mbid = recording.id,
            genres = genres,
            tags = tags,
            label = label,
            coverUrl = coverUrl,
            sources = sources,
            confidence = confidence,
        )
    }

    private fun pickRecording(
        candidates: List<MbRecording>,
        query: TrackQuery,
        fromIsrc: Boolean,
    ): MbPick<MbRecording>? {
        if (candidates.isEmpty()) return null
        val hasArtists = query.artists.any { it.isNotBlank() }
        val queryText = listOf(query.title, query.albumTitle).joinToString(" ")
        val scored = candidates.map { rec ->
            val titleScore = TextMatch.titleScore(query.title, rec.title)
            val artistScore = TextMatch.artistScore(query.artists, rec.artists)
            val durationScore = TextMatch.durationScore(query.durationMs, rec.lengthMs, DURATION_TOLERANCE_MS)
            val penalty = TextMatch.versionPenalty(listOf(rec.title, rec.disambiguation), queryText)
            val albumBonus = if (query.albumTitle.isNotBlank() && rec.releases.any { albumTitleMatches(query.albumTitle, it) }) {
                0.18
            } else {
                0.0
            }
            val rawScore = rec.score ?: 0
            val scoreBonus = rawScore.coerceIn(0, 100) / 100.0 * 0.05
            val videoFactor = if (rec.video) 0.85 else 1.0
            val total = (titleScore * 2.0 + artistScore * 1.0 + durationScore * 1.0 + albumBonus + scoreBonus) * penalty * videoFactor
            val diff = if (query.durationMs > 0L && rec.lengthMs > 0L) abs(query.durationMs - rec.lengthMs) else Long.MAX_VALUE
            MbPick(rec, titleScore, artistScore, penalty >= 0.999, total, diff, rawScore)
        }.sortedWith(
            compareByDescending<MbPick<MbRecording>> { it.total }
                .thenBy { it.durationDiff }
                .thenByDescending { it.rawScore },
        )
        val top = scored.first()
        val eligible = top.titleScore >= 0.55 && (!hasArtists || top.artistScore >= 0.5)
        if (eligible) return top
        if (fromIsrc) {
            // An ISRC is an authoritative identifier: tolerate a differently-worded local title
            // when the artist still matches or the ISRC resolved to a single recording.
            val artistOk = !hasArtists || top.artistScore >= 0.5
            if (artistOk && (scored.size == 1 || top.titleScore >= 0.3)) return top
        }
        return null
    }

    private fun albumTitleMatches(queryAlbum: String, release: MbRelease): Boolean {
        return TextMatch.titleScore(queryAlbum, release.title) >= 0.85 ||
            TextMatch.titleScore(queryAlbum, release.releaseGroup?.title) >= 0.85
    }

    private fun resolutionConfidence(rec: MbRecording, query: TrackQuery, queryText: String): Float {
        val titleScore = TextMatch.titleScore(query.title, rec.title)
        val artistScore = TextMatch.artistScore(query.artists, rec.artists)
        val durationOk = TextMatch.durationWithin(query.durationMs, rec.lengthMs, DURATION_TOLERANCE_MS)
        val clean = TextMatch.versionPenalty(listOf(rec.title, rec.disambiguation), queryText) >= 0.999
        val strong = titleScore >= 0.95 && artistScore >= 0.85 && durationOk && clean
        return if (strong) 0.85f else 0.65f
    }

    private fun mergeRecording(primary: MbRecording, detail: MbRecording): MbRecording = primary.copy(
        id = detail.id.ifBlank { primary.id },
        title = detail.title.ifBlank { primary.title },
        lengthMs = if (detail.lengthMs > 0L) detail.lengthMs else primary.lengthMs,
        disambiguation = detail.disambiguation.ifBlank { primary.disambiguation },
        firstReleaseDate = detail.firstReleaseDate ?: primary.firstReleaseDate,
        isrcs = dedupeNames(detail.isrcs + primary.isrcs, 8),
        artists = if (detail.artists.isNotEmpty()) detail.artists else primary.artists,
        genres = dedupeNames(detail.genres + primary.genres, MAX_GENRES),
        tags = dedupeNames(detail.tags + primary.tags, MAX_TAGS),
        releases = if (detail.releases.isNotEmpty()) detail.releases else primary.releases,
        score = primary.score ?: detail.score,
        video = detail.video || primary.video,
    )

    /** Prefers a release matching the local album title, then official studio albums, earliest first. */
    private fun chooseRelease(recording: MbRecording, albumQuery: String?): Pair<MbRelease?, MbReleaseGroup?> {
        val releases = recording.releases
        if (releases.isEmpty()) return null to null
        val qAlbum = albumQuery?.trim()?.takeIf { it.isNotEmpty() }
        val hints = "${qAlbum.orEmpty()} ${recording.title}".lowercase(Locale.ROOT)
        val hintsLive = hints.contains("live") || hints.contains("unplugged") || hints.contains("concert")
        val hintsCompilation = hints.contains("compilation") || hints.contains("greatest hits") ||
            hints.contains("best of") || hints.contains("anthology")
        val ranked = releases.map { release ->
            val group = release.releaseGroup
            val titleScore = if (qAlbum != null) {
                maxOf(
                    TextMatch.titleScore(qAlbum, release.title),
                    TextMatch.titleScore(qAlbum, group?.title),
                )
            } else {
                0.0
            }
            val albumMatch = qAlbum != null && titleScore >= 0.85
            val type = classifyAlbumType(group?.primaryType, group?.secondaryTypes.orEmpty())
            val typeAllowed = when (type) {
                "Live" -> hintsLive
                "Compilation" -> hintsCompilation
                else -> true
            }
            val typeScore = when {
                !typeAllowed -> -1.2
                type == "Album" -> 0.6
                type == "EP" -> 0.45
                type == "Single" -> 0.3
                type == "Live" || type == "Compilation" -> 0.35
                else -> 0.1
            }
            val officialScore = when (release.status?.lowercase(Locale.ROOT)) {
                "official" -> 0.5
                null -> 0.15
                else -> 0.0
            }
            val score = (if (albumMatch) 2.0 + titleScore else 0.0) + typeScore + officialScore
            release to score
        }.sortedWith(
            compareByDescending<Pair<MbRelease, Double>> { it.second }
                .thenBy { it.first.date ?: "9999" }
                .thenBy { it.first.id ?: "" },
        )
        val best = ranked.first().first
        val group = best.releaseGroup ?: releases.firstNotNullOfOrNull { it.releaseGroup }
        return best to group
    }

    /** Track/disc numbers are only present when the API response happens to embed media/tracks. */
    private fun findTrackPosition(recording: MbRecording, preferred: MbRelease?): Pair<Int?, Int?> {
        val ordered = buildList {
            if (preferred != null) add(preferred)
            for (release in recording.releases) {
                if (release !== preferred) add(release)
            }
        }
        for (release in ordered) {
            for (medium in release.media) {
                val disc = medium.position?.takeIf { it > 0 } ?: 1
                for (track in medium.tracks) {
                    val matchesRecording = track.recordingId != null && track.recordingId == recording.id
                    val matchesTitle = track.recordingId == null && track.title != null &&
                        TextMatch.titleScore(recording.title, track.title) >= 0.95
                    if ((matchesRecording || matchesTitle) && track.number != null) {
                        return track.number to disc
                    }
                }
            }
        }
        return null to null
    }

    // --------------------------------------------------------------------------------------------
    // Album enrichment
    // --------------------------------------------------------------------------------------------

    private suspend fun enrichAlbumInternal(query: AlbumQuery): AlbumProfile? {
        val title = query.title.trim()
        if (title.isEmpty()) return null
        val artist = query.artistName.trim()
        val lucene = buildSearchQuery("releasegroup", title, artist)
        if (lucene.isEmpty()) return null
        val searchUrl = releaseGroupSearchUrl(lucene)
        val searchRoot = http.getJson(searchUrl)?.asObj() ?: return null
        var candidates = searchRoot.objects("release-groups").orEmpty()
            .mapNotNull { parseReleaseGroup(it) }
            .filter { !it.id.isNullOrBlank() }
        if (candidates.isEmpty()) {
            val fallback = buildNormalizedSearchQuery("releasegroup", title, artist)
            if (fallback.isNotEmpty() && fallback != lucene) {
                val altRoot = http.getJson(releaseGroupSearchUrl(fallback))?.asObj()
                candidates = altRoot?.objects("release-groups").orEmpty()
                    .mapNotNull { parseReleaseGroup(it) }
                    .filter { !it.id.isNullOrBlank() }
            }
        }
        val picked = pickReleaseGroup(candidates, query) ?: return null
        var group = picked.value
        val groupId = group.id ?: return null

        val detail = http.getJson(
            mbUrl("release-group/$groupId", listOf("fmt" to "json", "inc" to RG_LOOKUP_INC)),
        )?.asObj()
        detail?.let { parseReleaseGroup(it) }?.let { group = mergeReleaseGroup(group, it) }

        // Best-effort official release browse supplies label and track count for the profile.
        var label: String? = null
        var trackCount: Int? = null
        val releaseRoot = http.getJson(
            mbUrl(
                "release",
                listOf("release-group" to groupId, "fmt" to "json", "limit" to "25", "inc" to RELEASE_BROWSE_INC),
            ),
        )?.asObj()
        val releases = releaseRoot?.objects("releases").orEmpty().mapNotNull { parseRelease(it) }
        if (releases.isNotEmpty()) {
            val official = releases.filter { it.status.equals("Official", ignoreCase = true) }
            val pool = (official.ifEmpty { releases }).sortedWith(
                compareBy<MbRelease> { it.date ?: "9999" }.thenBy { it.id ?: "" },
            )
            label = pool.firstNotNullOfOrNull { it.label }
            trackCount = pool.firstNotNullOfOrNull { trackCountOf(it) }
        }

        val releaseDate = normalizeIsoDate(group.firstReleaseDate)
        val artistName = group.artists.joinToString(", ").takeIf { it.isNotBlank() } ?: artist.takeIf { it.isNotBlank() }
        return AlbumProfile(
            albumId = query.albumId,
            mbid = groupId,
            title = group.title ?: title,
            artistName = artistName,
            albumType = classifyAlbumType(group.primaryType, group.secondaryTypes),
            releaseDate = releaseDate,
            year = parseYear(releaseDate),
            genres = dedupeNames(group.genres, MAX_GENRES),
            tags = dedupeNames(group.tags, MAX_TAGS),
            label = label,
            coverUrl = coverArtArchiveUrl(groupId),
            trackCount = trackCount,
            externalIds = mapOf("musicbrainz" to groupId),
            sourceUrls = mapOf("musicbrainz" to "https://musicbrainz.org/release-group/$groupId"),
            sources = listOf("musicbrainz", "cover_art_archive"),
            confidence = 0.8f,
        )
    }

    // --------------------------------------------------------------------------------------------
    // Catalog search + complete album tracklists
    // --------------------------------------------------------------------------------------------

    private suspend fun searchCatalogInternal(query: String, limit: Int): CatalogSearchResult {
        val q = query.trim()
        if (q.isEmpty()) return CatalogSearchResult()
        val n = limit.coerceIn(1, 20)
        val albums = searchReleaseGroups(q, n).map { group ->
            val id = group.id.orEmpty()
            CatalogAlbum(
                providerId = descriptor.id,
                providerItemId = id.takeIf { it.isNotBlank() },
                title = group.title.orEmpty(),
                artistName = group.artists.joinToString(", "),
                year = parseYear(group.firstReleaseDate),
                releaseDate = group.firstReleaseDate,
                albumType = classifyAlbumType(group.primaryType, group.secondaryTypes),
                coverUrl = coverArtArchiveUrl(id),
                genres = group.genres,
                tags = group.tags,
                mbid = id.takeIf { it.isNotBlank() },
                sourceUrl = "https://musicbrainz.org/release-group/$id",
                externalIds = if (id.isNotBlank()) mapOf("musicbrainz" to id) else emptyMap(),
                sources = listOf("musicbrainz", "cover_art_archive"),
            )
        }
        val artists = searchArtists(q, n).map { candidate ->
            CatalogArtist(
                providerId = descriptor.id,
                providerItemId = candidate.id,
                name = candidate.name,
                sourceUrl = "https://musicbrainz.org/artist/${candidate.id}",
            )
        }
        val tracks = searchRecordings(q, n).mapNotNull { recording ->
            val release = recording.releases.firstOrNull { it.releaseGroup?.id != null }
                ?: recording.releases.firstOrNull()
            val group = release?.releaseGroup
            CatalogTrackHit(
                providerId = descriptor.id,
                track = CatalogTrack(
                    title = recording.title,
                    artists = recording.artists,
                    durationMs = recording.lengthMs,
                    explicit = false,
                    isrc = recording.isrcs.firstOrNull(),
                    mbid = recording.id,
                    providerId = recording.id,
                ),
                albumTitle = release?.title ?: group?.title.orEmpty(),
                albumArtist = (group?.artists?.takeIf { it.isNotEmpty() } ?: recording.artists).joinToString(", "),
                albumProviderId = group?.id,
                albumCoverUrl = group?.id?.let { coverArtArchiveUrl(it) },
                year = parseYear(release?.date ?: group?.firstReleaseDate),
                releaseDate = release?.date ?: group?.firstReleaseDate,
                albumType = group?.let { classifyAlbumType(it.primaryType, it.secondaryTypes) },
            )
        }
        return CatalogSearchResult(tracks = tracks, albums = albums, artists = artists)
    }

    private suspend fun searchReleaseGroups(query: String, limit: Int): List<MbReleaseGroup> {
        val lucene = buildSearchQuery("releasegroup", query, "")
        if (lucene.isEmpty()) return emptyList()
        var root = http.getJson(releaseGroupSearchUrl(lucene, limit))?.asObj()
        var groups = root?.objects("release-groups").orEmpty().mapNotNull { parseReleaseGroup(it) }
            .filter { !it.id.isNullOrBlank() }
        if (groups.isEmpty()) {
            val fallback = buildNormalizedSearchQuery("releasegroup", query, "")
            if (fallback.isNotEmpty() && fallback != lucene) {
                root = http.getJson(releaseGroupSearchUrl(fallback, limit))?.asObj()
                groups = root?.objects("release-groups").orEmpty().mapNotNull { parseReleaseGroup(it) }
                    .filter { !it.id.isNullOrBlank() }
            }
        }
        return groups.take(limit)
    }

    private suspend fun searchArtists(query: String, limit: Int): List<MbArtistCandidate> {
        val lucene = buildSearchQuery("artist", query, "")
        if (lucene.isEmpty()) return emptyList()
        var root = http.getJson(artistSearchUrl(lucene, limit))?.asObj()
        var candidates = root?.objects("artists").orEmpty().mapNotNull { parseArtistCandidate(it) }
        if (candidates.isEmpty()) {
            val fallback = buildNormalizedSearchQuery("artist", query, "")
            if (fallback.isNotEmpty() && fallback != lucene) {
                root = http.getJson(artistSearchUrl(fallback, limit))?.asObj()
                candidates = root?.objects("artists").orEmpty().mapNotNull { parseArtistCandidate(it) }
            }
        }
        return candidates.take(limit)
    }

    private suspend fun searchRecordings(query: String, limit: Int): List<MbRecording> {
        val lucene = buildSearchQuery("recording", query, "")
        if (lucene.isEmpty()) return emptyList()
        var root = http.getJson(recordingSearchUrl(lucene, limit))?.asObj()
        var recordings = root?.objects("recordings").orEmpty().mapNotNull { parseRecording(it) }
        if (recordings.isEmpty()) {
            val fallback = buildNormalizedSearchQuery("recording", query, "")
            if (fallback.isNotEmpty() && fallback != lucene) {
                root = http.getJson(recordingSearchUrl(fallback, limit))?.asObj()
                recordings = root?.objects("recordings").orEmpty().mapNotNull { parseRecording(it) }
            }
        }
        return recordings.take(limit)
    }

    private suspend fun fetchAlbumTracklistInternal(album: CatalogAlbum): CatalogAlbum? {
        val title = album.title.trim()
        if (title.isEmpty()) return null
        var groupId = listOf(
            album.providerItemId,
            album.externalIds["musicbrainz"],
            album.mbid,
        ).firstOrNull { it != null && isUuid(it.trim()) }?.trim()
        if (groupId == null) {
            val artist = album.artistName.trim()
            val lucene = buildSearchQuery("releasegroup", title, artist)
            if (lucene.isEmpty()) return null
            var root = http.getJson(releaseGroupSearchUrl(lucene))?.asObj()
            var candidates = root?.objects("release-groups").orEmpty().mapNotNull { parseReleaseGroup(it) }
                .filter { !it.id.isNullOrBlank() }
            if (candidates.isEmpty()) {
                val fallback = buildNormalizedSearchQuery("releasegroup", title, artist)
                if (fallback.isNotEmpty() && fallback != lucene) {
                    root = http.getJson(releaseGroupSearchUrl(fallback))?.asObj()
                    candidates = root?.objects("release-groups").orEmpty().mapNotNull { parseReleaseGroup(it) }
                        .filter { !it.id.isNullOrBlank() }
                }
            }
            val picked = pickReleaseGroup(
                candidates,
                AlbumQuery(albumId = "", title = title, artistName = artist, year = album.year, trackCount = album.trackCount),
            )?.value ?: return null
            groupId = picked.id ?: return null
        }
        val groupIdValue: String = groupId ?: return null
        var group = parseReleaseGroup(
            http.getJson(mbUrl("release-group/$groupIdValue", listOf("fmt" to "json", "inc" to RG_LOOKUP_INC)))?.asObj(),
        )
        val releaseRoot = http.getJson(
            mbUrl(
                "release",
                listOf("release-group" to groupIdValue, "fmt" to "json", "limit" to "25", "inc" to RELEASE_BROWSE_INC),
            ),
        )?.asObj()
        val releases = releaseRoot?.objects("releases").orEmpty().mapNotNull { parseRelease(it) }
        val official = releases.filter { it.status.equals("Official", ignoreCase = true) }
        val pool = (official.ifEmpty { releases }).sortedWith(
            compareBy<MbRelease> { it.date ?: "9999" }.thenBy { it.id ?: "" },
        )
        val releaseId = pool.firstOrNull { it.id != null }?.id
        val releaseJson = releaseId?.let { id ->
            http.getJson(
                mbUrl("release/$id", listOf("fmt" to "json", "inc" to "recordings+artist-credits+labels+media+release-groups")),
            )?.asObj()
        }
        val releaseGroupJson = releaseJson?.obj("release-group")
        if (group == null && releaseGroupJson != null) group = parseReleaseGroup(releaseGroupJson)
        val releaseTitle = releaseJson?.str("title") ?: pool.firstOrNull()?.title
        val releaseDate = normalizeIsoDate(releaseJson?.str("date")) ?: group?.firstReleaseDate
        val label = releaseJson?.objects("label-info").orEmpty()
            .mapNotNull { info -> info.obj("label")?.str("name") ?: info.str("label") }
            .firstOrNull() ?: pool.firstNotNullOfOrNull { it.label }
        val tracks = ArrayList<CatalogTrack>()
        val media = releaseJson?.objects("media").orEmpty()
        for ((mediumIndex, medium) in media.withIndex()) {
            val discNumber = medium.int("position")?.takeIf { it > 0 } ?: (mediumIndex + 1)
            val trackObjects = medium.objects("tracks").orEmpty()
            for ((trackIndex, track) in trackObjects.withIndex()) {
                val recording = track.obj("recording")
                val trackTitle = track.str("title") ?: recording?.str("title") ?: continue
                val artists = parseCredits(track).ifEmpty { parseCredits(recording) }
                val length = track.long("length")?.takeIf { it > 0 } ?: recording?.long("length") ?: 0L
                val recordingId = recording?.str("id")
                tracks += CatalogTrack(
                    title = trackTitle,
                    artists = artists,
                    durationMs = length,
                    trackNumber = parseTrackNumber(track.str("number")) ?: (trackIndex + 1),
                    discNumber = discNumber,
                    explicit = false,
                    isrc = recording?.strings("isrcs")?.firstOrNull()?.takeIf { it.isNotBlank() },
                    mbid = recordingId,
                    providerId = recordingId,
                )
            }
        }
        if (tracks.isEmpty()) return null
        val artistName = group?.artists?.joinToString(", ").orEmpty().ifBlank { album.artistName }
        val genres = dedupeNames((group?.genres.orEmpty() + album.genres), MAX_GENRES)
        val tags = dedupeNames((group?.tags.orEmpty() + album.tags), MAX_TAGS)
        val finalTitle = group?.title ?: releaseTitle ?: album.title
        return CatalogAlbum(
            providerId = descriptor.id,
            providerItemId = groupIdValue,
            title = finalTitle,
            artistName = artistName,
            year = parseYear(releaseDate) ?: album.year,
            releaseDate = releaseDate,
            albumType = classifyAlbumType(group?.primaryType, group?.secondaryTypes.orEmpty()) ?: album.albumType,
            coverUrl = coverArtArchiveUrl(groupIdValue),
            trackCount = tracks.size,
            label = label,
            genres = genres,
            tags = tags,
            mbid = groupIdValue,
            sourceUrl = "https://musicbrainz.org/release-group/$groupIdValue",
            externalIds = mapOf("musicbrainz" to groupIdValue),
            tracks = tracks,
            sources = listOf("musicbrainz", "cover_art_archive"),
        )
    }

    private suspend fun fetchArtistCatalogInternal(artist: CatalogArtist): CatalogArtist? {
        val name = artist.name.trim()
        if (name.isEmpty()) return null
        var mbid = artist.providerItemId?.trim()?.takeIf { isUuid(it) }
        if (mbid == null) {
            val lucene = buildSearchQuery("artist", name, "")
            if (lucene.isEmpty()) return null
            val root = http.getJson(artistSearchUrl(lucene))?.asObj()
            val candidates = root?.objects("artists").orEmpty().mapNotNull { parseArtistCandidate(it) }
            mbid = pickArtistCandidate(candidates, name)?.id
        }
        if (mbid == null) return null
        val lookup = fetchArtistLookup(mbid)
        return CatalogArtist(
            providerId = descriptor.id,
            providerItemId = mbid,
            name = lookup?.str("name") ?: name,
            genres = dedupeNames(lookup?.namedList("genres").orEmpty(), MAX_GENRES),
            sourceUrl = "https://musicbrainz.org/artist/$mbid",
        )
    }

    private fun pickReleaseGroup(candidates: List<MbReleaseGroup>, query: AlbumQuery): MbPick<MbReleaseGroup>? {
        if (candidates.isEmpty()) return null
        val hasArtist = query.artistName.isNotBlank()
        val queryText = "${query.title} ${query.artistName}".trim()
        val scored = candidates.map { group ->
            val titleScore = TextMatch.titleScore(query.title, group.title)
            val artistScore = TextMatch.artistScore(listOf(query.artistName), group.artists)
            val penalty = TextMatch.versionPenalty(
                listOf(group.title, group.primaryType, group.secondaryTypes.joinToString(" ")),
                queryText,
            )
            val typeBonus = when (classifyAlbumType(group.primaryType, group.secondaryTypes)) {
                "Album" -> 0.12
                "EP" -> 0.08
                "Single" -> 0.04
                "Live", "Compilation" -> -0.08
                else -> 0.0
            }
            val yearBonus = if (query.year != null && parseYear(group.firstReleaseDate) == query.year) 0.1 else 0.0
            val total = (titleScore * 2.0 + artistScore + typeBonus + yearBonus) * penalty
            MbPick(group, titleScore, artistScore, penalty >= 0.999, total, Long.MAX_VALUE, 0)
        }.sortedByDescending { it.total }
        val top = scored.first()
        val ok = top.titleScore >= 0.6 && (!hasArtist || top.artistScore >= 0.5)
        return if (ok) top else null
    }

    private fun mergeReleaseGroup(base: MbReleaseGroup, detail: MbReleaseGroup): MbReleaseGroup = base.copy(
        id = detail.id ?: base.id,
        title = detail.title ?: base.title,
        primaryType = detail.primaryType ?: base.primaryType,
        secondaryTypes = detail.secondaryTypes.ifEmpty { base.secondaryTypes },
        firstReleaseDate = detail.firstReleaseDate ?: base.firstReleaseDate,
        genres = dedupeNames(detail.genres + base.genres, MAX_GENRES),
        tags = dedupeNames(detail.tags + base.tags, MAX_TAGS),
        artists = detail.artists.ifEmpty { base.artists },
    )

    private fun trackCountOf(release: MbRelease): Int? {
        val counts = release.media.mapNotNull { medium ->
            medium.trackCount?.takeIf { it > 0 } ?: medium.tracks.size.takeIf { it > 0 }
        }
        return counts.takeIf { it.isNotEmpty() }?.sum()?.takeIf { it > 0 }
    }

    // --------------------------------------------------------------------------------------------
    // Artist enrichment
    // --------------------------------------------------------------------------------------------

    private suspend fun enrichArtistInternal(query: ArtistQuery): ArtistProfile? {
        val name = query.name.trim()
        if (name.isEmpty()) return null
        var mbid: String? = query.mbidHint?.trim()?.takeIf { isUuid(it) }
        var lookup: JsonObject? = null
        if (mbid != null) {
            lookup = fetchArtistLookup(mbid)
            if (lookup == null) mbid = null
        }
        if (mbid == null) {
            val lucene = buildSearchQuery("artist", name, "")
            if (lucene.isEmpty()) return null
            val searchRoot = http.getJson(artistSearchUrl(lucene))?.asObj() ?: return null
            var candidates = searchRoot.objects("artists").orEmpty().mapNotNull { parseArtistCandidate(it) }
            if (candidates.isEmpty()) {
                val fallback = buildNormalizedSearchQuery("artist", name, "")
                if (fallback.isNotEmpty() && fallback != lucene) {
                    val altRoot = http.getJson(artistSearchUrl(fallback))?.asObj()
                    candidates = altRoot?.objects("artists").orEmpty().mapNotNull { parseArtistCandidate(it) }
                }
            }
            val chosen = pickArtistCandidate(candidates, name) ?: return null
            mbid = chosen.id
            lookup = fetchArtistLookup(chosen.id)
        }
        val artistMbid: String = mbid
        val artistJson = lookup ?: return null
        val discography = fetchDiscography(artistMbid)
        return buildArtistProfile(query, artistMbid, artistJson, discography)
    }

    private suspend fun fetchArtistLookup(mbid: String): JsonObject? = http.getJson(
        mbUrl("artist/$mbid", listOf("fmt" to "json", "inc" to ARTIST_LOOKUP_INC)),
    )?.asObj()

    private fun pickArtistCandidate(candidates: List<MbArtistCandidate>, name: String): MbArtistCandidate? {
        return candidates
            .filter { TextMatch.sameName(it.name, name) }
            .sortedWith(
                compareByDescending<MbArtistCandidate> { it.score }
                    .thenByDescending { artistTypeRank(it.type) },
            )
            .firstOrNull()
    }

    private fun artistTypeRank(type: String?): Int = when (type?.trim()?.lowercase(Locale.ROOT)) {
        "group" -> 3
        "person" -> 2
        "orchestra", "choir" -> 1
        else -> 0
    }

    private suspend fun fetchDiscography(mbid: String): List<DiscographyRelease> {
        val out = LinkedHashMap<String, DiscographyRelease>()
        var offset = 0
        var page = 0
        while (page < MAX_DISCOGRAPHY_PAGES && out.size < MAX_DISCOGRAPHY) {
            val url = mbUrl(
                "release-group",
                listOf(
                    "artist" to mbid,
                    "fmt" to "json",
                    "limit" to PAGE_SIZE.toString(),
                    "offset" to offset.toString(),
                    "inc" to "genres+tags",
                ),
            )
            val root = http.getJson(url)?.asObj() ?: break
            val groups = root.objects("release-groups").orEmpty()
            val total = root.int("release-group-count") ?: groups.size
            for (element in groups) {
                val group = parseReleaseGroup(element) ?: continue
                val title = group.title?.takeIf { it.isNotBlank() } ?: continue
                val key = group.id ?: "${TextMatch.normalize(title)}|${group.firstReleaseDate.orEmpty()}"
                if (key in out) continue
                out[key] = DiscographyRelease(
                    title = title,
                    mbid = group.id,
                    year = parseYear(group.firstReleaseDate),
                    releaseDate = group.firstReleaseDate,
                    albumType = classifyAlbumType(group.primaryType, group.secondaryTypes) ?: "Other",
                    coverUrl = coverArtArchiveUrl(group.id),
                    trackCount = null,
                    albumId = null,
                )
                if (out.size >= MAX_DISCOGRAPHY) break
            }
            page++
            offset += groups.size
            if (groups.isEmpty() || offset >= total) break
        }
        return out.values.toList()
    }

    private fun buildArtistProfile(
        query: ArtistQuery,
        mbid: String,
        json: JsonObject,
        discography: List<DiscographyRelease>,
    ): ArtistProfile {
        val canonicalName = json.str("name") ?: query.name.trim()
        val lifeSpan = json.obj("life-span")

        val aliases = LinkedHashSet<String>()
        for (alias in json.objects("aliases").orEmpty()) {
            val aliasName = alias.str("name")
            val aliasSort = alias.str("sort-name")
            if (aliasName != null && !TextMatch.sameName(aliasName, canonicalName)) aliases += aliasName
            if (aliasSort != null && !TextMatch.sameName(aliasSort, canonicalName) &&
                (aliasName == null || TextMatch.normalize(aliasSort) != TextMatch.normalize(aliasName))
            ) {
                aliases += aliasSort
            }
        }

        val members = LinkedHashSet<String>()
        val sourceUrls = LinkedHashMap<String, String>()
        sourceUrls["musicbrainz"] = "https://musicbrainz.org/artist/$mbid"
        for (relation in json.objects("relations").orEmpty()) {
            val type = relation.str("type") ?: continue
            if (type.equals("member of band", ignoreCase = true)) {
                relation.obj("artist")?.str("name")?.takeIf { it.isNotBlank() }?.let { members += it }
                continue
            }
            val lowerType = type.lowercase(Locale.ROOT)
            if (lowerType != "wikipedia" && lowerType != "wikidata") continue
            val resource = relation.obj("url")?.str("resource") ?: continue
            if ((resource.startsWith("https://") || resource.startsWith("http://")) && lowerType !in sourceUrls) {
                sourceUrls[lowerType] = resource
            }
        }

        return ArtistProfile(
            artistId = query.artistId,
            mbid = mbid,
            name = canonicalName,
            sortName = json.str("sort-name"),
            disambiguation = json.str("disambiguation"),
            genres = dedupeNames(json.namedList("genres"), MAX_GENRES),
            tags = dedupeNames(json.namedList("tags"), MAX_TAGS),
            country = json.str("country"),
            area = json.obj("area")?.str("name") ?: json.obj("begin-area")?.str("name"),
            formedYear = parseYear(lifeSpan?.str("begin")),
            disbandedYear = parseYear(lifeSpan?.str("end")),
            members = members.take(MAX_MEMBERS).toList(),
            discography = discography,
            aliases = aliases.take(MAX_ALIASES).toList(),
            sourceUrls = sourceUrls,
            sources = listOf("musicbrainz", "cover_art_archive"),
            confidence = 0.85f,
        )
    }

    // --------------------------------------------------------------------------------------------
    // URL building + parsing
    // --------------------------------------------------------------------------------------------

    private fun mbUrl(path: String, params: List<Pair<String, String>> = emptyList()): String {
        val builder = WS_BASE.toHttpUrl().newBuilder()
        for (segment in path.split('/')) {
            if (segment.isNotEmpty()) builder.addPathSegment(segment)
        }
        for ((key, value) in params) builder.addQueryParameter(key, value)
        return builder.build().toString()
    }

    private fun buildSearchQuery(field: String, title: String, artist: String): String {
        val parts = ArrayList<String>(2)
        val cleanTitle = TextMatch.lucenePhrase(title)
        if (cleanTitle.isNotEmpty()) parts += "$field:\"$cleanTitle\""
        val cleanArtist = TextMatch.lucenePhrase(artist)
        if (cleanArtist.isNotEmpty()) parts += "artist:\"$cleanArtist\""
        return parts.joinToString(" AND ")
    }

    /** Fallback query using normalised tokens (accent-free, lowercase, expanded abbreviations). */
    private fun buildNormalizedSearchQuery(field: String, title: String, artist: String): String {
        val parts = ArrayList<String>(2)
        val cleanTitle = TextMatch.normalize(title)
        if (cleanTitle.isNotEmpty()) parts += "$field:\"$cleanTitle\""
        val cleanArtist = TextMatch.normalize(artist)
        if (cleanArtist.isNotEmpty()) parts += "artist:\"$cleanArtist\""
        return parts.joinToString(" AND ")
    }

    private fun recordingSearchUrl(query: String, limit: Int = 5): String = mbUrl(
        "recording",
        listOf("query" to query, "fmt" to "json", "limit" to limit.toString(), "inc" to RECORDING_SEARCH_INC),
    )

    private fun releaseGroupSearchUrl(query: String, limit: Int = 5): String = mbUrl(
        "release-group",
        listOf("query" to query, "fmt" to "json", "limit" to limit.toString(), "inc" to RG_SEARCH_INC),
    )

    private fun artistSearchUrl(query: String, limit: Int = 5): String = mbUrl(
        "artist",
        listOf("query" to query, "fmt" to "json", "limit" to limit.toString()),
    )

    private fun parseCredits(container: JsonObject?): List<String> {
        return container?.objects("artist-credit").orEmpty().mapNotNull { credit ->
            (credit.str("name") ?: credit.obj("artist")?.str("name") ?: credit.obj("artist")?.str("sort-name"))
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }
    }

    private fun parseReleaseGroup(obj: JsonObject?): MbReleaseGroup? {
        if (obj == null) return null
        val id = obj.str("id")
        val title = obj.str("title")
        if (id == null && title == null) return null
        return MbReleaseGroup(
            id = id,
            title = title,
            primaryType = obj.str("primary-type"),
            secondaryTypes = obj.strings("secondary-types").map { it.trim() }.filter { it.isNotEmpty() },
            firstReleaseDate = normalizeIsoDate(obj.str("first-release-date")),
            genres = dedupeNames(obj.namedList("genres"), MAX_GENRES),
            tags = dedupeNames(obj.namedList("tags"), MAX_TAGS),
            artists = parseCredits(obj),
        )
    }

    private fun parseRelease(obj: JsonObject): MbRelease? {
        val id = obj.str("id")
        val title = obj.str("title")
        if (id == null && title == null) return null
        val label = obj.objects("label-info").orEmpty()
            .mapNotNull { info -> info.obj("label")?.str("name") ?: info.str("label") }
            .firstOrNull()
        val media = obj.objects("media").orEmpty().map { medium ->
            val tracks = medium.objects("tracks").orEmpty().map { track ->
                MbTrack(
                    number = parseTrackNumber(track.str("number")),
                    title = track.str("title"),
                    lengthMs = track.long("length") ?: 0L,
                    recordingId = track.obj("recording")?.str("id"),
                )
            }
            MbMedium(
                position = medium.int("position")?.takeIf { it > 0 },
                trackCount = medium.int("track-count")?.takeIf { it > 0 },
                tracks = tracks,
            )
        }
        return MbRelease(
            id = id,
            title = title,
            date = normalizeIsoDate(obj.str("date")),
            status = obj.str("status"),
            releaseGroup = parseReleaseGroup(obj.obj("release-group")),
            label = label,
            media = media,
        )
    }

    private fun parseTrackNumber(raw: String?): Int? =
        raw?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() }?.takeIf { it > 0 }

    private fun parseRecording(obj: JsonObject): MbRecording? {
        val id = obj.str("id") ?: return null
        return MbRecording(
            id = id,
            title = obj.str("title").orEmpty(),
            lengthMs = obj.long("length") ?: 0L,
            disambiguation = obj.str("disambiguation").orEmpty(),
            firstReleaseDate = normalizeIsoDate(obj.str("first-release-date")),
            isrcs = dedupeNames(obj.strings("isrcs"), 8),
            artists = parseCredits(obj),
            genres = dedupeNames(obj.namedList("genres"), MAX_GENRES),
            tags = dedupeNames(obj.namedList("tags"), MAX_TAGS),
            releases = obj.objects("releases").orEmpty().mapNotNull { parseRelease(it) },
            score = obj.int("score"),
            video = obj.bool("video") == true,
        )
    }

    private fun parseArtistCandidate(obj: JsonObject): MbArtistCandidate? {
        val id = obj.str("id")?.takeIf { isUuid(it) } ?: return null
        val name = obj.str("name") ?: return null
        return MbArtistCandidate(
            id = id,
            name = name,
            score = obj.int("score") ?: 0,
            type = obj.str("type"),
            disambiguation = obj.str("disambiguation"),
        )
    }

    private fun isUuid(value: String): Boolean = UUID_REGEX.matches(value)

    // --------------------------------------------------------------------------------------------
    // Internal models
    // --------------------------------------------------------------------------------------------

    private data class MbPick<T>(
        val value: T,
        val titleScore: Double,
        val artistScore: Double,
        val cleanVersion: Boolean,
        val total: Double,
        val durationDiff: Long,
        val rawScore: Int,
    )

    private data class MbRecording(
        val id: String,
        val title: String,
        val lengthMs: Long,
        val disambiguation: String,
        val firstReleaseDate: String?,
        val isrcs: List<String>,
        val artists: List<String>,
        val genres: List<String>,
        val tags: List<String>,
        val releases: List<MbRelease>,
        val score: Int? = null,
        val video: Boolean = false,
    )

    private data class MbRelease(
        val id: String?,
        val title: String?,
        val date: String?,
        val status: String?,
        val releaseGroup: MbReleaseGroup?,
        val label: String?,
        val media: List<MbMedium>,
    )

    private data class MbReleaseGroup(
        val id: String?,
        val title: String?,
        val primaryType: String?,
        val secondaryTypes: List<String>,
        val firstReleaseDate: String?,
        val genres: List<String>,
        val tags: List<String>,
        val artists: List<String>,
    )

    private data class MbMedium(
        val position: Int?,
        val trackCount: Int?,
        val tracks: List<MbTrack>,
    )

    private data class MbTrack(
        val number: Int?,
        val title: String?,
        val lengthMs: Long,
        val recordingId: String?,
    )

    private data class MbArtistCandidate(
        val id: String,
        val name: String,
        val score: Int,
        val type: String?,
        val disambiguation: String?,
    )

    private companion object {
        const val WS_BASE = "https://musicbrainz.org/ws/2"
        const val MIN_INTERVAL_MS = 1100L
        const val DURATION_TOLERANCE_MS = 12_000L
        const val HEALTH_ARTIST_MBID = "20aa23e3-3532-42ca-acf6-e8c2e9df2688"
        const val RECORDING_SEARCH_INC = "artist-credits+releases+isrcs+genres+tags"
        const val RECORDING_LOOKUP_INC = "artist-credits+releases+release-groups+isrcs+genres+tags"
        const val RG_SEARCH_INC = "artist-credits+genres+tags"
        const val RG_LOOKUP_INC = "artist-credits+genres+tags"
        const val RELEASE_BROWSE_INC = "labels+media"
        const val ARTIST_LOOKUP_INC = "genres+tags+url-rels+artist-rels+aliases"
        const val MAX_GENRES = 12
        const val MAX_TAGS = 16
        const val MAX_ALIASES = 25
        const val MAX_MEMBERS = 50
        const val MAX_DISCOGRAPHY = 200
        const val MAX_DISCOGRAPHY_PAGES = 2
        const val PAGE_SIZE = 100
        val UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    }
}
