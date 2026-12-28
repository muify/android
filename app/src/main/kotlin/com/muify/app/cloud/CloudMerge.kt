package com.muify.app.cloud

import com.muify.app.model.AlbumIdentity
import com.muify.app.model.AlbumProfile
import com.muify.app.model.AppData
import com.muify.app.model.ArtistProfile
import com.muify.app.model.ArtistRef
import com.muify.app.model.MuifyIds
import com.muify.app.model.Playlist
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.model.UNKNOWN_ALBUM
import com.muify.app.model.stableId
import java.text.Normalizer
import java.util.Locale

/**
 * Text normalization for cloud identity matching, consistent with the cloud server's Python
 * `normalize_text` (cloud/muify_cloud/common.py):
 *  - NFKD decompose and drop combining marks (accents)
 *  - lowercase (Locale.ROOT)
 *  - '&' -> ' and '
 *  - replace punctuation / symbols with a space (keeping letters, digits, '_' and whitespace)
 *  - collapse runs of whitespace to one space and trim
 */
object CloudText {
    fun normalize(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        val nfkd = Normalizer.normalize(value, Normalizer.Form.NFKD)
        val stripped = StringBuilder(nfkd.length)
        for (ch in nfkd) {
            if (!isCombiningMark(ch)) stripped.append(ch)
        }
        val lower = stripped.toString().lowercase(Locale.ROOT)
        // Single-pass replacement of the old NON_WORD/WHITESPACE regexes: much faster for the
        // tens of thousands of names normalized on every cloud sync.
        val out = StringBuilder(lower.length + 8)
        var lastWasSpace = true
        var i = 0
        while (i < lower.length) {
            val cp = lower.codePointAt(i)
            i += Character.charCount(cp)
            when {
                cp == '&'.code -> {
                    for (ch in " and ") {
                        if (ch == ' ') {
                            if (!lastWasSpace) {
                                out.append(' ')
                                lastWasSpace = true
                            }
                        } else {
                            out.append(ch)
                            lastWasSpace = false
                        }
                    }
                }
                cp == '_'.code || isWordCodePoint(cp) -> {
                    out.appendCodePoint(cp)
                    lastWasSpace = false
                }
                else -> {
                    // Punctuation, symbols, control chars and whitespace all collapse to one space.
                    if (!lastWasSpace) {
                        out.append(' ')
                        lastWasSpace = true
                    }
                }
            }
        }
        if (out.isNotEmpty() && out[out.length - 1] == ' ') out.setLength(out.length - 1)
        return out.toString()
    }

    private fun isWordCodePoint(cp: Int): Boolean =
        Character.isLetter(cp) || Character.isDigit(cp) ||
            Character.getType(cp) == Character.LETTER_NUMBER.toInt() ||
            Character.getType(cp) == Character.OTHER_NUMBER.toInt()

    private fun isCombiningMark(ch: Char): Boolean = when (Character.getType(ch)) {
        Character.NON_SPACING_MARK.toInt(),
        Character.COMBINING_SPACING_MARK.toInt(),
        Character.ENCLOSING_MARK.toInt(),
        -> true
        else -> false
    }
}

/** Cloud catalog snapshot fetched from `/v1/archive/{artists,albums,tracks}`. */
data class CloudCatalog(
    val artists: List<CloudArtistDto> = emptyList(),
    val albums: List<CloudAlbumDto> = emptyList(),
    val tracks: List<CloudTrackDto> = emptyList(),
)

/** Counts describing what one [CloudMerge.merge] call did. */
data class CloudMergeReport(
    val artistsAdded: Int = 0,
    val artistsUpdated: Int = 0,
    val artistsUnchanged: Int = 0,
    val albumsAdded: Int = 0,
    val albumsUpdated: Int = 0,
    val albumsUnchanged: Int = 0,
    val tracksAdded: Int = 0,
    val tracksUpdated: Int = 0,
    val tracksUnchanged: Int = 0,
    /** Local artists/albums/tracks absent from the cloud manifest; kept byte-for-byte unchanged. */
    val localOnlyArtistsKept: Int = 0,
    val localOnlyAlbumsKept: Int = 0,
    val localOnlyTracksKept: Int = 0,
    /** Matched entities whose metadata changed because the cloud value took precedence. */
    val conflictsResolvedCloudWins: Int = 0,
    /** Tracks in the merged library currently linked to a cloud track id. */
    val cloudTracksLinked: Int = 0,
) {
    val tracksChanged: Int get() = tracksAdded + tracksUpdated
    val hasChanges: Boolean
        get() = artistsAdded + artistsUpdated + albumsAdded + albumsUpdated + tracksAdded + tracksUpdated > 0
}

data class CloudMergeResult(
    val appData: AppData,
    val report: CloudMergeReport,
)

/** Outcome of [CloudMerge.applyCloudStatuses]: the updated snapshot plus classified cloud ids. */
data class CloudStatusApplyOutcome(
    val data: AppData,
    val result: CloudStatusApplyResult,
)

/**
 * Pure merge of a cloud catalog into an [AppData] snapshot with **cloud precedence on conflicts**.
 *
 * Rules:
 *  - Local-only artists/albums/tracks (not in the cloud manifest) are never deleted or mutated.
 *  - Playlists, liked songs, recent plays, synced folders, Telegram state, settings and local
 *    cover paths stay intact; existing track ids never change, so playlists keep working.
 *  - Cloud artists match local artists by normalized name (or an existing `cloudArtistId` link);
 *    cloud albums match by normalized primary artist + album title (or `cloudAlbumId`); cloud
 *    tracks match by an existing `cloudTrackId` link, ISRC, or normalized artist+album+title.
 *  - On a match, the cloud-provided metadata fields overwrite the local values (title, artist
 *    names, album title, duration, year, track/disc numbers, genre, ISRC, cover URL, cloud audio
 *    availability). Local audio and local cover files are preserved; when cloud audio was already
 *    attached ([applyCloudAudio]), that audio/source stays in place.
 *  - New cloud entities are added, and a generated "Cloud Archive" system playlist lists every
 *    cloud-linked track (no user playlist is ever modified).
 */
object CloudMerge {
    /**
     * Hard cap for the generated Cloud Archive system playlist. Large archives can link well
     * over 140k tracks; 250k matches the Linux client's `MAX_PLAYLIST_TRACKS` fix in v1.0.2.
     */
    internal const val MAX_CLOUD_PLAYLIST_TRACKS = 250_000

    /** Clamps a generated playlist's track ids to [limit], preserving manifest order. */
    internal fun capCloudPlaylistTrackIds(
        ids: List<String>,
        limit: Int = MAX_CLOUD_PLAYLIST_TRACKS,
    ): List<String> = when {
        limit <= 0 -> emptyList()
        ids.size <= limit -> ids
        else -> ids.subList(0, limit).toList()
    }

    fun artistKey(name: String?): String = CloudText.normalize(name)

    fun albumKey(artistName: String?, albumTitle: String?): String =
        "${CloudText.normalize(artistName)}|${CloudText.normalize(albumTitle)}"

    fun trackKey(artistName: String?, albumTitle: String?, title: String?): String =
        "${CloudText.normalize(artistName)}|${CloudText.normalize(albumTitle)}|${CloudText.normalize(title)}"

    /** Attaches a downloaded cloud audio file to [track]; cloud audio/source takes precedence. */
    fun applyCloudAudio(track: Track, audioPath: String, coverPath: String? = null): Track = track.copy(
        audioPath = audioPath,
        localCoverPath = track.localCoverPath ?: coverPath?.takeIf { it.isNotBlank() },
        source = SourceKind.CLOUD,
        cloudSource = true,
        cloudAudioAvailable = true,
    )

    /**
     * Links an unlinked local [track] to a cloud track id returned by `POST /v1/requests` while
     * marking its audio as queued. Existing cloud links are returned unchanged so a queued
     * response never overwrites an established link.
     */
    fun linkCloudTrack(
        track: Track,
        cloudTrackId: String,
        cloudArtistId: String?,
        cloudAlbumId: String?,
        audioStatus: String = "queued",
        updatedAt: Long = 0L,
    ): Track {
        val id = cloudTrackId.trim()
        if (id.isEmpty()) return track
        if (!track.cloudTrackId.isNullOrBlank()) return track
        return track.copy(
            cloudTrackId = id,
            cloudArtistId = cloudArtistId?.trim()?.takeIf { it.isNotEmpty() } ?: track.cloudArtistId,
            cloudAlbumId = cloudAlbumId?.trim()?.takeIf { it.isNotEmpty() } ?: track.cloudAlbumId,
            cloudAudioAvailable = false,
            cloudAudioStatus = audioStatus,
            cloudUpdatedAt = maxOf(track.cloudUpdatedAt, updatedAt.coerceAtLeast(0L)),
        )
    }

    /**
     * Applies one `POST /v1/tracks/status` item to a linked [track] without a manifest sync.
     *
     * Updates `cloudAudioStatus`, `cloudAudioAvailable` (`audioAvailable` or status `available`),
     * `cloudUpdatedAt` (never moves backwards) and the audio-scoped revision fields; every other
     * track field is preserved. `found=false` items (stale cloud id / server without the track)
     * and `audioStatus=="none"` items (the provider sets `queued` synchronously when a request
     * succeeds, so `none` for a pending id means acquisition failed) are terminal failures and
     * mark the track unavailable/`failed`. Returns [track] unchanged when cloud is disabled, the
     * track is not linked (or linked to another cloud id), or nothing changed.
     */
    fun applyCloudStatus(track: Track, status: CloudTrackStatusDto, cloudEnabled: Boolean): Track {
        if (!cloudEnabled) return track
        val linkedId = track.cloudTrackId?.trim().orEmpty()
        if (linkedId.isEmpty()) return track
        val statusId = status.id.trim()
        if (statusId.isNotEmpty() && statusId != linkedId) return track
        val audioStatus = when {
            !status.found -> "failed"
            else -> status.audioStatus.trim().lowercase(Locale.ROOT).ifEmpty { "none" }
                .let { if (it == "none") "failed" else it }
        }
        val available = status.found && (status.audioAvailable || audioStatus == "available")
        val updated = track.copy(
            cloudAudioAvailable = available,
            cloudAudioStatus = audioStatus,
            cloudUpdatedAt = maxOf(track.cloudUpdatedAt, status.updatedAt.coerceAtLeast(0L)),
            cloudSha256 = if (available) status.audioSha256?.takeIf { it.isNotBlank() } else null,
            cloudSizeBytes = if (available) status.audioSizeBytes.coerceAtLeast(0L) else 0L,
            cloudDownloadedAt = if (available) status.audioDownloadedAt?.coerceAtLeast(0L) ?: 0L else 0L,
            cloudContentType = if (available) status.audioContentType?.takeIf { it.isNotBlank() } else null,
        )
        return if (updated == track) track else updated
    }

    /**
     * Applies a batch of status items to the linked tracks in [data] atomically and classifies
     * the payload's cloud ids. A no-op (empty result, same [data] instance) unless [cloudEnabled]
     * is true and the cloud state holds a saved token.
     *
     * Every item with a non-blank id is considered. Available (`found && (audioAvailable ||
     * audioStatus=="available")`) takes precedence over terminal (`found=false`, `failed`,
     * `needs_source`, or `none`). Unknown cloud ids are still classified; they just match no track.
     */
    fun applyCloudStatuses(
        data: AppData,
        statuses: List<CloudTrackStatusDto>,
        cloudEnabled: Boolean,
    ): CloudStatusApplyOutcome {
        val empty = CloudStatusApplyResult(emptyList(), emptyList(), emptyList())
        if (!cloudEnabled || data.cloud.token.isBlank() || statuses.isEmpty()) {
            return CloudStatusApplyOutcome(data, empty)
        }
        val byCloudId = LinkedHashMap<String, CloudTrackStatusDto>()
        for (status in statuses) {
            val id = status.id.trim()
            if (id.isEmpty()) continue
            byCloudId.putIfAbsent(id, status)
        }
        if (byCloudId.isEmpty()) return CloudStatusApplyOutcome(data, empty)

        val availableCloudIds = ArrayList<String>()
        val terminalCloudIds = ArrayList<String>()
        for ((id, status) in byCloudId) {
            val audioStatus = status.audioStatus.trim().lowercase(Locale.ROOT).ifEmpty { "none" }
            val available = status.found && (status.audioAvailable || audioStatus == "available")
            when {
                available -> availableCloudIds += id
                !status.found ||
                    audioStatus == "failed" ||
                    audioStatus == "needs_source" ||
                    audioStatus == "none" -> terminalCloudIds += id
            }
        }

        val updatedLocalTrackIds = ArrayList<String>()
        // Copy the track list lazily: a status tick with no matching/changed local track keeps
        // the original list instance without allocating a full-library copy.
        var updatedTracks: MutableList<Track>? = null
        for (index in data.tracks.indices) {
            val track = data.tracks[index]
            val cloudId = track.cloudTrackId?.trim().orEmpty()
            if (cloudId.isEmpty()) continue
            val status = byCloudId[cloudId] ?: continue
            val updated = applyCloudStatus(track, status, cloudEnabled = true)
            if (updated !== track) {
                val list = updatedTracks ?: data.tracks.toMutableList().also { updatedTracks = it }
                list[index] = updated
                updatedLocalTrackIds += track.id
            }
        }
        val nextData = updatedTracks?.let { data.copy(tracks = it) } ?: data
        return CloudStatusApplyOutcome(
            data = nextData,
            result = CloudStatusApplyResult(
                updatedLocalTrackIds = updatedLocalTrackIds,
                availableCloudIds = availableCloudIds,
                terminalCloudIds = terminalCloudIds,
            ),
        )
    }

    fun merge(data: AppData, catalog: CloudCatalog, now: Long = System.currentTimeMillis()): CloudMergeResult {
        val cleanArtists = catalog.artists.filter { it.id.isNotBlank() || it.name.isNotBlank() }
        val cleanAlbums = catalog.albums.filter { it.id.isNotBlank() || it.title.isNotBlank() }
        val cleanTracks = catalog.tracks.filter { it.id.isNotBlank() || it.title.isNotBlank() }

        val cloudArtistNames = HashMap<String, String>()
        for (artist in cleanArtists) {
            if (artist.id.isNotBlank() && artist.name.isNotBlank()) cloudArtistNames[artist.id] = artist.name.trim()
        }

        // ---- Local artist indexes -----------------------------------------------------------------
        val localArtistIds = LinkedHashSet<String>()
        val localArtistIdByCloudId = HashMap<String, String>()
        val localArtistIdByKey = HashMap<String, String>()
        val artistProfiles = data.artistProfiles.toMutableMap()
        for ((id, profile) in data.artistProfiles) {
            localArtistIds += id
            profile.cloudArtistId?.takeIf { it.isNotBlank() }?.let { localArtistIdByCloudId.putIfAbsent(it, id) }
            val name = profile.name?.takeIf { it.isNotBlank() }
            if (name != null) localArtistIdByKey.putIfAbsent(artistKey(name), id)
        }
        for (track in data.tracks) {
            for (ref in track.artists) {
                localArtistIds += ref.id
                val key = artistKey(ref.name)
                if (key.isNotEmpty()) localArtistIdByKey.putIfAbsent(key, ref.id)
            }
        }

        // ---- Artists ------------------------------------------------------------------------------
        val localArtistIdByCloudArtistId = HashMap<String, String>()
        val cloudArtistLocalIdByKey = HashMap<String, String>()
        val matchedLocalArtistIds = HashSet<String>()
        var artistsAdded = 0
        var artistsUpdated = 0
        var artistsUnchanged = 0
        var conflicts = 0
        for (artist in cleanArtists) {
            val key = artistKey(artist.name)
            val existingLocalId = artist.id.takeIf { it.isNotBlank() }?.let { localArtistIdByCloudId[it] }
                ?: key.takeIf { it.isNotEmpty() }?.let { localArtistIdByKey[it] }
            val localId = existingLocalId
                ?: stableId("ar", artist.name.trim().lowercase(Locale.ROOT).ifBlank { artist.id })
            val existingProfile = artistProfiles[localId]
            val existedLocally = existingProfile != null || existingLocalId != null || localId in localArtistIds
            val updatedProfile = withCloudArtist(existingProfile, artist, localId)
            if (updatedProfile != existingProfile) artistProfiles[localId] = updatedProfile
            if (artist.id.isNotBlank()) localArtistIdByCloudArtistId[artist.id] = localId
            if (key.isNotEmpty()) cloudArtistLocalIdByKey.putIfAbsent(key, localId)
            matchedLocalArtistIds += localId
            when {
                !existedLocally -> artistsAdded++
                updatedProfile != existingProfile -> {
                    artistsUpdated++
                    conflicts++
                }
                else -> artistsUnchanged++
            }
        }

        // ---- Local album indexes ------------------------------------------------------------------
        val localAlbumIds = LinkedHashSet<String>()
        val localAlbumIdByCloudId = HashMap<String, String>()
        val localAlbumIdByKey = HashMap<String, String>()
        val albumProfiles = data.albumProfiles.toMutableMap()
        for (track in data.tracks) {
            val albumId = track.albumId?.takeIf { it.isNotBlank() } ?: continue
            localAlbumIds += albumId
            val primaryArtist = track.artists.firstOrNull { it.name.isNotBlank() }?.name
            localAlbumIdByKey.putIfAbsent(albumKey(primaryArtist, track.albumTitle), albumId)
        }
        for ((id, profile) in data.albumProfiles) {
            localAlbumIds += id
            profile.cloudAlbumId?.takeIf { it.isNotBlank() }?.let { localAlbumIdByCloudId.putIfAbsent(it, id) }
            val title = profile.title?.takeIf { it.isNotBlank() }
            val artistName = profile.artistName?.takeIf { it.isNotBlank() }
            if (title != null && artistName != null) {
                localAlbumIdByKey.putIfAbsent(albumKey(artistName, title), id)
            }
        }

        // ---- Albums -------------------------------------------------------------------------------
        val cloudAlbumsById = LinkedHashMap<String, CloudAlbumDto>()
        for (album in cleanAlbums) {
            if (album.id.isNotBlank()) cloudAlbumsById.putIfAbsent(album.id, album)
        }
        // First non-blank track artist per album, computed once (avoids scanning all tracks per album).
        val cloudAlbumFirstArtist = HashMap<String, String>()
        for (track in cleanTracks) {
            val albumId = track.albumId?.takeIf { it.isNotBlank() } ?: continue
            if (cloudAlbumFirstArtist.containsKey(albumId)) continue
            track.artists.firstOrNull { it.isNotBlank() }?.trim()?.let { cloudAlbumFirstArtist[albumId] = it }
        }
        val cloudAlbumLocalIdById = HashMap<String, String>()
        val cloudAlbumTitleById = HashMap<String, String>()
        val cloudAlbumArtistNameById = HashMap<String, String>()
        val matchedLocalAlbumIds = HashSet<String>()
        var albumsAdded = 0
        var albumsUpdated = 0
        var albumsUnchanged = 0
        for (album in cleanAlbums) {
            val cloudArtistName = albumArtistName(album, cloudArtistNames, cloudAlbumFirstArtist)
            val title = album.title.trim()
            val key = if (cloudArtistName != null && title.isNotEmpty()) albumKey(cloudArtistName, title) else ""
            val existingLocalId = album.id.takeIf { it.isNotBlank() }?.let { localAlbumIdByCloudId[it] }
                ?: key.takeIf { it.isNotEmpty() }?.let { localAlbumIdByKey[it] }
            val canonicalId = AlbumIdentity.canonicalId(title.ifBlank { UNKNOWN_ALBUM }, cloudArtistName)
            val localId = existingLocalId ?: canonicalId
            val existingProfile = albumProfiles[localId]
            val existedLocally = existingLocalId != null || localId in localAlbumIds || existingProfile != null
            val updatedProfile = withCloudAlbum(existingProfile, album, localId, cloudArtistName)
            if (updatedProfile != existingProfile) albumProfiles[localId] = updatedProfile
            if (album.id.isNotBlank()) {
                cloudAlbumLocalIdById[album.id] = localId
                cloudAlbumTitleById[album.id] = title
                cloudAlbumArtistNameById[album.id] = cloudArtistName.orEmpty()
            }
            matchedLocalAlbumIds += localId
            when {
                !existedLocally -> albumsAdded++
                updatedProfile != existingProfile -> {
                    albumsUpdated++
                    conflicts++
                }
                else -> albumsUnchanged++
            }
        }

        // ---- Local track indexes ------------------------------------------------------------------
        val tracksByCloudId = HashMap<String, Int>()
        val tracksByIsrc = HashMap<String, Int>()
        val tracksByKey = HashMap<String, Int>()
        for ((index, track) in data.tracks.withIndex()) {
            track.cloudTrackId?.takeIf { it.isNotBlank() }?.let { tracksByCloudId.putIfAbsent(it, index) }
            track.isrc?.trim()?.takeIf { it.isNotEmpty() }?.let { tracksByIsrc.putIfAbsent(it.uppercase(Locale.ROOT), index) }
            val primaryArtist = track.artists.firstOrNull { it.name.isNotBlank() }?.name
            val key = trackKey(primaryArtist, track.albumTitle, track.title)
            if (CloudText.normalize(track.title).isNotEmpty()) tracksByKey.putIfAbsent(key, index)
        }

        // ---- Tracks -------------------------------------------------------------------------------
        val resultTracks = data.tracks.toMutableList()
        val usedTrackIds = resultTracks.mapTo(HashSet()) { it.id }
        val claimedLocalIndexes = HashSet<Int>()
        val matchedLocalTrackIndexes = HashSet<Int>()
        var tracksAdded = 0
        var tracksUpdated = 0
        var tracksUnchanged = 0
        var addedOrder = 0

        fun localArtistIdForName(name: String, fallbackId: String?): String {
            val key = artistKey(name)
            key.takeIf { it.isNotEmpty() }?.let { cloudArtistLocalIdByKey[it] }?.let { return it }
            key.takeIf { it.isNotEmpty() }?.let { localArtistIdByKey[it] }?.let { return it }
            return fallbackId ?: stableId("ar", name.trim().lowercase(Locale.ROOT))
        }

        for (cloud in cleanTracks) {
            val cloudAlbum = cloud.albumId?.takeIf { it.isNotBlank() }?.let { cloudAlbumsById[it] }
            val trackArtistNames = cloud.artists.map { it.trim() }.filter { it.isNotEmpty() }
                .ifEmpty { listOfNotNull(cloudArtistNames[cloud.artistId]?.takeIf { it.isNotBlank() }) }

            val isrcKey = cloud.isrc?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT)
            val primaryArtistName = trackArtistNames.firstOrNull()
            val cloudKey = trackKey(primaryArtistName, cloudAlbum?.title, cloud.title)

            var matchIndex = cloud.id.takeIf { it.isNotBlank() }?.let { tracksByCloudId[it] }
            if (matchIndex == null && isrcKey != null) {
                matchIndex = tracksByIsrc[isrcKey]?.takeIf { it !in claimedLocalIndexes }
            }
            if (matchIndex == null && CloudText.normalize(cloud.title).isNotEmpty()) {
                matchIndex = tracksByKey[cloudKey]?.takeIf { it !in claimedLocalIndexes }
            }

            val mappedAlbumId = cloud.albumId?.takeIf { it.isNotBlank() }?.let { cloudAlbumLocalIdById[it] }
            val existing = matchIndex?.let { resultTracks[it] }

            if (existing == null) {
                val albumTitle = cloudAlbum?.title?.trim()?.takeIf { it.isNotEmpty() }
                    ?: cloudAlbumTitleById[cloud.albumId.orEmpty()]?.takeIf { it.isNotEmpty() }
                    ?: UNKNOWN_ALBUM
                val artists = trackArtistNames.map { name ->
                    ArtistRef(localArtistIdForName(name, fallbackId = null), name)
                }.ifEmpty {
                    val localId = localArtistIdForName(UNKNOWN_ALBUM, fallbackId = null)
                    listOf(ArtistRef(localId, UNKNOWN_ALBUM))
                }
                val albumArtist = cloudAlbumArtistNameById[cloud.albumId.orEmpty()]
                    ?.takeIf { it.isNotBlank() }
                    ?: artists.firstOrNull()?.name
                val albumId = mappedAlbumId ?: AlbumIdentity.canonicalId(albumTitle, albumArtist)
                val newId = allocateTrackId(cloud, usedTrackIds)
                val genres = cloudAlbum?.genres?.cleanList().orEmpty()
                val created = Track(
                    id = newId,
                    title = cloud.title.trim().ifBlank { "Unknown Track" },
                    artists = artists,
                    albumId = albumId,
                    albumTitle = albumTitle,
                    durationMs = cloud.durationMs.coerceAtLeast(0L),
                    trackNumber = cloud.trackNumber.coerceAtLeast(0),
                    discNumber = cloud.discNumber.takeIf { it > 0 } ?: 1,
                    explicit = cloud.explicit,
                    coverUrl = cloudAlbum?.coverUrl?.takeIf { isHttpUrl(it) },
                    localCoverPath = null,
                    audioPath = null,
                    source = SourceKind.CLOUD,
                    sourceUrl = cloud.sourceUrl?.takeIf { it.isNotBlank() },
                    license = cloud.license?.takeIf { it.isNotBlank() },
                    addedAt = now - addedOrder,
                    year = cloudAlbum?.year,
                    genre = genres.firstOrNull(),
                    genres = genres,
                    label = cloudAlbum?.label?.takeIf { it.isNotBlank() },
                    releaseDate = cloudAlbum?.releaseDate?.takeIf { it.isNotBlank() },
                    albumType = cloudAlbum?.albumType?.takeIf { it.isNotBlank() },
                    isrc = cloud.isrc?.trim()?.takeIf { it.isNotEmpty() },
                    cloudTrackId = cloud.id.takeIf { it.isNotBlank() },
                    cloudArtistId = cloud.artistId.takeIf { it.isNotBlank() },
                    cloudAlbumId = cloud.albumId?.takeIf { it.isNotBlank() },
                    cloudAudioAvailable = cloud.hasCloudAudio,
                    cloudAudioStatus = cloud.audioStatus,
                    cloudSha256 = cloud.audio?.sha256?.takeIf { it.isNotBlank() },
                    cloudSizeBytes = cloud.audio?.sizeBytes?.coerceAtLeast(0L) ?: 0L,
                    cloudDownloadedAt = cloud.audio?.downloadedAt?.coerceAtLeast(0L) ?: 0L,
                    cloudContentType = cloud.audio?.contentType?.takeIf { it.isNotBlank() },
                    cloudUpdatedAt = cloud.updatedAt,
                    cloudSource = false,
                )
                addedOrder++
                resultTracks += created
                tracksAdded++
                cloud.id.takeIf { it.isNotBlank() }?.let { tracksByCloudId.putIfAbsent(it, resultTracks.lastIndex) }
            } else {
                val index = matchIndex
                claimedLocalIndexes += index
                matchedLocalTrackIndexes += index

                val finalArtistNames = trackArtistNames.ifEmpty { existing.artists.map { it.name } }
                val finalArtists = finalArtistNames.mapIndexed { position, name ->
                    val sameNamedLocal = existing.artists.getOrNull(position)
                        ?.takeIf { artistKey(it.name) == artistKey(name) }
                        ?: existing.artists.firstOrNull { artistKey(it.name) == artistKey(name) }
                    ArtistRef(localArtistIdForName(name, fallbackId = sameNamedLocal?.id), name)
                }.ifEmpty { existing.artists }

                val cloudAlbumTitle = cloudAlbum?.title?.trim()?.takeIf { it.isNotEmpty() }
                val finalAlbumTitle = cloudAlbumTitle ?: existing.albumTitle
                val finalAlbumId = mappedAlbumId ?: existing.albumId
                    ?: AlbumIdentity.canonicalId(finalAlbumTitle, finalArtists.firstOrNull { it.name.isNotBlank() }?.name)
                val genres = cloudAlbum?.genres?.cleanList().orEmpty()

                val merged = existing.copy(
                    title = cloud.title.trim().takeIf { it.isNotEmpty() } ?: existing.title,
                    artists = if (finalArtists.isNotEmpty()) finalArtists else existing.artists,
                    albumId = finalAlbumId,
                    albumTitle = finalAlbumTitle,
                    durationMs = cloud.durationMs.takeIf { it > 0L } ?: existing.durationMs,
                    trackNumber = cloud.trackNumber.takeIf { it > 0 } ?: existing.trackNumber,
                    discNumber = cloud.discNumber.takeIf { it > 0 } ?: existing.discNumber,
                    explicit = existing.explicit || cloud.explicit,
                    coverUrl = cloudAlbum?.coverUrl?.takeIf { isHttpUrl(it) } ?: existing.coverUrl,
                    year = cloudAlbum?.year ?: existing.year,
                    genre = genres.firstOrNull() ?: existing.genre,
                    genres = genres.ifEmpty { existing.genres },
                    label = cloudAlbum?.label?.takeIf { it.isNotBlank() } ?: existing.label,
                    releaseDate = cloudAlbum?.releaseDate?.takeIf { it.isNotBlank() } ?: existing.releaseDate,
                    albumType = cloudAlbum?.albumType?.takeIf { it.isNotBlank() } ?: existing.albumType,
                    isrc = cloud.isrc?.trim()?.takeIf { it.isNotEmpty() } ?: existing.isrc,
                    sourceUrl = existing.sourceUrl ?: cloud.sourceUrl?.takeIf { it.isNotBlank() },
                    license = existing.license ?: cloud.license?.takeIf { it.isNotBlank() },
                    cloudTrackId = cloud.id.takeIf { it.isNotBlank() } ?: existing.cloudTrackId,
                    cloudArtistId = cloud.artistId.takeIf { it.isNotBlank() } ?: existing.cloudArtistId,
                    cloudAlbumId = cloud.albumId?.takeIf { it.isNotBlank() } ?: existing.cloudAlbumId,
                    cloudAudioAvailable = cloud.hasCloudAudio,
                    cloudAudioStatus = cloud.audioStatus,
                    cloudSha256 = cloud.audio?.sha256?.takeIf { it.isNotBlank() },
                    cloudSizeBytes = cloud.audio?.sizeBytes?.coerceAtLeast(0L) ?: 0L,
                    cloudDownloadedAt = cloud.audio?.downloadedAt?.coerceAtLeast(0L) ?: 0L,
                    cloudContentType = cloud.audio?.contentType?.takeIf { it.isNotBlank() },
                    cloudUpdatedAt = maxOf(existing.cloudUpdatedAt, cloud.updatedAt),
                )
                if (merged != existing) {
                    resultTracks[index] = merged
                    tracksUpdated++
                    conflicts++
                } else {
                    tracksUnchanged++
                }
            }
        }

        // ---- Cloud Archive system playlist (never touches user playlists) -------------------------
        val linkedIds = resultTracks.filter { !it.cloudTrackId.isNullOrBlank() }.map { it.id }
        val playlists = if (linkedIds.isEmpty()) {
            data.playlists
        } else {
            ensureCloudPlaylist(data.playlists, linkedIds, now)
        }

        // ---- Local-only counts (from the pre-merge snapshot) --------------------------------------
        val localOnlyTracksKept = data.tracks.indices.count { it !in matchedLocalTrackIndexes }
        val localOnlyArtistsKept = localArtistIds.count { it !in matchedLocalArtistIds }
        val localOnlyAlbumsKept = localAlbumIds.count { it !in matchedLocalAlbumIds }

        val report = CloudMergeReport(
            artistsAdded = artistsAdded,
            artistsUpdated = artistsUpdated,
            artistsUnchanged = artistsUnchanged,
            albumsAdded = albumsAdded,
            albumsUpdated = albumsUpdated,
            albumsUnchanged = albumsUnchanged,
            tracksAdded = tracksAdded,
            tracksUpdated = tracksUpdated,
            tracksUnchanged = tracksUnchanged,
            localOnlyArtistsKept = localOnlyArtistsKept,
            localOnlyAlbumsKept = localOnlyAlbumsKept,
            localOnlyTracksKept = localOnlyTracksKept,
            conflictsResolvedCloudWins = conflicts,
            cloudTracksLinked = linkedIds.size,
        )
        val mergedData = data.copy(
            tracks = resultTracks,
            artistProfiles = artistProfiles,
            albumProfiles = albumProfiles,
            playlists = playlists,
        )
        return CloudMergeResult(mergedData, report)
    }

    private fun albumArtistName(
        album: CloudAlbumDto,
        cloudArtistNames: Map<String, String>,
        albumFirstArtist: Map<String, String>,
    ): String? = cloudArtistNames[album.artistId]?.takeIf { it.isNotBlank() }
        ?: albumFirstArtist[album.id]?.takeIf { it.isNotBlank() }

    private fun withCloudArtist(existing: ArtistProfile?, cloud: CloudArtistDto, localId: String): ArtistProfile {
        val base = existing ?: ArtistProfile(artistId = localId)
        return base.copy(
            artistId = localId,
            name = cloud.name.trim().takeIf { it.isNotEmpty() } ?: base.name,
            sortName = cloud.sortName?.trim()?.takeIf { it.isNotEmpty() } ?: base.sortName,
            bio = cloud.bio?.trim()?.takeIf { it.isNotEmpty() } ?: base.bio,
            shortBio = cloud.shortBio?.trim()?.takeIf { it.isNotEmpty() } ?: base.shortBio,
            imageUrl = cloud.imageUrl?.takeIf { isHttpUrl(it) } ?: base.imageUrl,
            genres = cloud.genres.cleanList().ifEmpty { base.genres },
            tags = cloud.tags.cleanList().ifEmpty { base.tags },
            country = cloud.country?.trim()?.takeIf { it.isNotEmpty() } ?: base.country,
            formedYear = cloud.formedYear ?: base.formedYear,
            disbandedYear = cloud.disbandedYear ?: base.disbandedYear,
            members = cloud.members.cleanList().ifEmpty { base.members },
            cloudArtistId = cloud.id.takeIf { it.isNotBlank() } ?: base.cloudArtistId,
            cloudUpdatedAt = if (cloud.updatedAt > 0L) cloud.updatedAt else base.cloudUpdatedAt,
        )
    }

    private fun withCloudAlbum(
        existing: AlbumProfile?,
        cloud: CloudAlbumDto,
        localId: String,
        artistName: String?,
    ): AlbumProfile {
        val base = existing ?: AlbumProfile(albumId = localId)
        return base.copy(
            albumId = localId,
            title = cloud.title.trim().takeIf { it.isNotEmpty() } ?: base.title,
            artistName = artistName?.takeIf { it.isNotBlank() } ?: base.artistName,
            albumType = cloud.albumType?.trim()?.takeIf { it.isNotEmpty() } ?: base.albumType,
            releaseDate = cloud.releaseDate?.trim()?.takeIf { it.isNotEmpty() } ?: base.releaseDate,
            year = cloud.year ?: base.year,
            genres = cloud.genres.cleanList().ifEmpty { base.genres },
            label = cloud.label?.trim()?.takeIf { it.isNotEmpty() } ?: base.label,
            coverUrl = cloud.coverUrl?.takeIf { isHttpUrl(it) } ?: base.coverUrl,
            trackCount = cloud.trackCount.takeIf { it > 0 } ?: base.trackCount,
            cloudAlbumId = cloud.id.takeIf { it.isNotBlank() } ?: base.cloudAlbumId,
            cloudUpdatedAt = if (cloud.updatedAt > 0L) cloud.updatedAt else base.cloudUpdatedAt,
        )
    }

    private fun allocateTrackId(cloud: CloudTrackDto, usedIds: MutableSet<String>): String {
        val cloudId = cloud.id.trim()
        if (cloudId.startsWith("tr-")) {
            if (usedIds.add(cloudId)) return cloudId
        }
        val baseKey = "cloud|${cloudId.ifBlank { "${cloud.title}|${cloud.artistId}|${cloud.albumId}" }}"
        var candidate = stableId("tr", baseKey)
        var counter = 1
        while (!usedIds.add(candidate)) {
            candidate = stableId("tr", "$baseKey|$counter")
            counter++
        }
        return candidate
    }

    /** Ensures the reserved [MuifyIds.CLOUD_PLAYLIST] exists and lists all cloud-linked tracks. */
    private fun ensureCloudPlaylist(playlists: List<Playlist>, linkedIds: List<String>, now: Long): List<Playlist> {
        val index = playlists.indexOfFirst { it.id == MuifyIds.CLOUD_PLAYLIST }
        val linkedSet = linkedIds.toSet()
        if (index < 0) {
            val playlist = Playlist(
                id = MuifyIds.CLOUD_PLAYLIST,
                name = "Cloud Archive",
                description = "Music merged from your Muify Cloud archive.",
                trackIds = capCloudPlaylistTrackIds(linkedIds.distinct()),
                createdAt = now,
                updatedAt = now,
                isEditable = false,
                owner = "You",
                source = "system",
            )
            return playlists + playlist
        }
        val existing = playlists[index]
        // Set lookups keep this O(n): the Cloud Archive playlist can hold tens of thousands of ids.
        val existingIds = existing.trackIds.toHashSet()
        val ordered = capCloudPlaylistTrackIds(
            existing.trackIds.filter { it in linkedSet }.distinct() +
                linkedIds.filterNot { it in existingIds }.distinct(),
        )
        val updated = existing.copy(
            name = existing.name.ifBlank { "Cloud Archive" },
            description = existing.description.ifBlank { "Music merged from your Muify Cloud archive." },
            trackIds = ordered,
            updatedAt = if (ordered != existing.trackIds) now else existing.updatedAt,
            isEditable = false,
            source = "system",
        )
        if (updated == existing) return playlists
        return playlists.toMutableList().also { it[index] = updated }
    }

    private fun List<String>.cleanList(): List<String> =
        map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) }

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("https://", ignoreCase = true) || value.startsWith("http://", ignoreCase = true)
}
