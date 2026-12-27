package com.muify.app.search

import com.muify.app.model.Album
import com.muify.app.model.AppData
import com.muify.app.model.Artist
import com.muify.app.model.Playlist
import com.muify.app.model.Track
import java.text.Normalizer
import java.util.Locale

enum class MatchKind { EXACT, SMART }

data class SearchHit<T>(
    val value: T,
    /** 0..~140 relevance score; higher is better. */
    val score: Double,
    val kind: MatchKind,
    val reasons: List<String>,
)

sealed interface TopSearchResult {
    val score: Double
    val kind: MatchKind
    val reasons: List<String>

    data class TrackTop(val track: Track, override val score: Double, override val kind: MatchKind, override val reasons: List<String>) : TopSearchResult
    data class ArtistTop(val artist: Artist, override val score: Double, override val kind: MatchKind, override val reasons: List<String>) : TopSearchResult
    data class AlbumTop(val album: Album, override val score: Double, override val kind: MatchKind, override val reasons: List<String>) : TopSearchResult
    data class PlaylistTop(val playlist: Playlist, override val score: Double, override val kind: MatchKind, override val reasons: List<String>) : TopSearchResult
}

data class UnifiedSearchResults(
    val query: String = "",
    val normalizedQuery: String = "",
    val topResult: TopSearchResult? = null,
    val tracks: List<SearchHit<Track>> = emptyList(),
    val artists: List<SearchHit<Artist>> = emptyList(),
    val albums: List<SearchHit<Album>> = emptyList(),
    val playlists: List<SearchHit<Playlist>> = emptyList(),
) {
    val isEmpty: Boolean
        get() = tracks.isEmpty() && artists.isEmpty() && albums.isEmpty() && playlists.isEmpty()
}

/**
 * Muify's single-action search. Exact matches (full string, spacing, prefixes, exact words,
 * ISRC/MBID) and smart matches (fuzzy spelling, word reordering, cross-field combinations,
 * aliases, genres/tags/bio/label) are scored in one pass and merged into one ranked result set.
 * There is deliberately no "exact mode" vs "smart mode".
 */
object MuSearch {

    private val MIN_TRACK_SCORE = 34.0
    private val MIN_ARTIST_SCORE = 34.0
    private val MIN_ALBUM_SCORE = 34.0
    private val MIN_PLAYLIST_SCORE = 34.0
    private const val MAX_TRACKS = 80
    private const val MAX_ARTISTS = 40
    private const val MAX_ALBUMS = 40
    private const val MAX_PLAYLISTS = 30
    private const val MAX_PREPARED_CACHE_ENTRIES = 40_000

    private data class QueryInfo(
        val raw: String,
        val norm: String,
        val compact: String,
        val tokens: List<String>,
    )

    private data class FieldInput(
        val text: String,
        val weight: Double,
        val label: String,
        val allowFuzzy: Boolean = true,
    )

    /** Normalization/tokenization result for a raw field string, reused across queries and entities. */
    private data class PreparedText(
        val normalized: String,
        val compact: String,
        val tokens: List<String>,
    )

    // Bounded LRU of normalized field text. Large libraries repeat artists, genres, albums and
    // descriptions across thousands of tracks; this also prevents entityMatch from normalizing
    // every field a second time for the cross-field tokens on each query.
    private val preparedTextCache = object : LinkedHashMap<String, PreparedText>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PreparedText>?): Boolean =
            size > MAX_PREPARED_CACHE_ENTRIES
    }

    private fun preparedText(raw: String): PreparedText {
        synchronized(preparedTextCache) {
            preparedTextCache[raw]?.let { return it }
        }
        val norm = normalizeText(raw)
        val tokens = if (norm.isEmpty()) emptyList() else norm.split(' ').filter { it.isNotEmpty() }
        val prepared = PreparedText(norm, compactOf(norm), tokens)
        synchronized(preparedTextCache) {
            preparedTextCache[raw] = prepared
            while (preparedTextCache.size > MAX_PREPARED_CACHE_ENTRIES) {
                val eldest = preparedTextCache.entries.iterator()
                if (!eldest.hasNext()) break
                eldest.next()
                eldest.remove()
            }
        }
        return prepared
    }

    private data class FieldMatch(
        val score: Double,
        val exact: Boolean,
        val reasons: List<String>,
    )

    private data class EntityMatch(
        val score: Double,
        val exact: Boolean,
        val reasons: List<String>,
    )

    private data class TokenMatch(
        val score: Double,
        val reason: String,
        val strong: Boolean,
    )

    /**
     * Case-, diacritic- and script-tolerant normalization: Persian/Arabic letter variants,
     * tatweel, harakat, ZWNJ and Persian/Arabic digits are unified, punctuation becomes spaces.
     */
    fun normalizeText(raw: String): String {
        if (raw.isBlank()) return ""
        val mapped = StringBuilder(raw.length)
        for (ch in raw) {
            when {
                ch == 'ي' || ch == 'ى' || ch == 'ئ' -> mapped.append('ی')
                ch == 'ك' -> mapped.append('ک')
                ch == 'ة' -> mapped.append('ه')
                ch == 'أ' || ch == 'إ' || ch == 'آ' || ch == 'ٱ' -> mapped.append('ا')
                ch == 'ؤ' -> mapped.append('و')
                ch == 'ـ' || ch in 'ً'..'ٟ' || ch == 'ٰ' -> Unit
                ch == '‌' || ch == '‍' || ch == '‎' || ch == '‏' -> mapped.append(' ')
                ch in '۰'..'۹' -> mapped.append(('0' + (ch - '۰')))
                ch in '٠'..'٩' -> mapped.append(('0' + (ch - '٠')))
                else -> mapped.append(ch)
            }
        }
        val decomposed = Normalizer.normalize(mapped.toString(), Normalizer.Form.NFD)
        // Single allocation pass instead of three regex replacements; called for every track,
        // artist, album, genre and tag field when preparing the search cache.
        val cleaned = StringBuilder(decomposed.length)
        var pendingSpace = false
        var i = 0
        while (i < decomposed.length) {
            val cp = decomposed.codePointAt(i)
            i += Character.charCount(cp)
            if (Character.getType(cp) == Character.NON_SPACING_MARK.toInt()) continue
            if (Character.isLetterOrDigit(cp)) {
                if (pendingSpace && cleaned.isNotEmpty()) cleaned.append(' ')
                pendingSpace = false
                cleaned.appendCodePoint(cp)
            } else {
                pendingSpace = true
            }
        }
        return cleaned.toString().lowercase(Locale.ROOT)
    }

    private fun compactOf(normalized: String): String = normalized.replace(" ", "")

    private fun queryInfo(raw: String): QueryInfo {
        val norm = normalizeText(raw)
        return QueryInfo(raw.trim(), norm, compactOf(norm), norm.split(' ').filter { it.isNotEmpty() })
    }

    fun search(
        data: AppData,
        rawQuery: String,
        isPlayable: (Track) -> Boolean = { it.hasAudio },
        limitTracks: Int = MAX_TRACKS,
        limitArtists: Int = MAX_ARTISTS,
        limitAlbums: Int = MAX_ALBUMS,
        limitPlaylists: Int = MAX_PLAYLISTS,
    ): UnifiedSearchResults {
        val q = queryInfo(rawQuery)
        if (q.norm.isEmpty()) return UnifiedSearchResults(query = rawQuery)
        val likedIds = data.likedPlaylist?.trackIds?.toHashSet() ?: emptySet()
        val aliasesByArtistId = data.artistProfiles.mapValues { (_, p) -> p.aliases }

        // --- Tracks ---------------------------------------------------------------------------
        val trackHits = ArrayList<SearchHit<Track>>()
        val playableByTrackId = HashMap<String, Boolean>()
        for (track in data.tracks) {
            val fields = buildList {
                add(FieldInput(track.title, 1.0, "title"))
                add(FieldInput(track.artistLine, 0.92, "artist"))
                if (track.albumTitle.isNotBlank()) add(FieldInput(track.albumTitle, 0.66, "album"))
                if (track.genres.isNotEmpty()) add(FieldInput(track.genres.joinToString(" "), 0.46, "genre"))
                if (track.tags.isNotEmpty()) add(FieldInput(track.tags.joinToString(" "), 0.40, "tag"))
                track.label?.takeIf { it.isNotBlank() }?.let { add(FieldInput(it, 0.36, "label", allowFuzzy = false)) }
                track.primaryArtist?.id?.let { id ->
                    aliasesByArtistId[id]?.takeIf { it.isNotEmpty() }?.let { add(FieldInput(it.joinToString(" "), 0.86, "artist alias")) }
                }
            }
            var match = entityMatch(q, fields)
            // Identifier lookups are always exact and work even when no text field matches.
            val compactRaw = q.compact
            val isrcExact = !track.isrc.isNullOrBlank() && track.isrc!!.lowercase().filter { it.isLetterOrDigit() } == compactRaw
            val mbidExact = !track.mbid.isNullOrBlank() && track.mbid!!.lowercase() == q.norm.replace(" ", "-")
            if (match == null && !isrcExact && !mbidExact) continue
            var score = (match?.score ?: 0.0) * 100.0
            var reasons = match?.reasons?.toMutableList() ?: mutableListOf()
            var exact = match?.exact ?: false
            if (isrcExact) {
                score = 140.0
                reasons = mutableListOf("ISRC match")
                exact = true
            } else if (mbidExact) {
                score = 140.0
                reasons = mutableListOf("MusicBrainz recording match")
                exact = true
            }
            val playable = isPlayable(track)
            playableByTrackId[track.id] = playable
            if (playable) score += 1.5
            if (track.id in likedIds) score += 0.5
            if (track.isEnriched) score += 0.25
            if (score >= MIN_TRACK_SCORE) {
                trackHits += SearchHit(
                    value = track,
                    score = score,
                    kind = if (exact) MatchKind.EXACT else MatchKind.SMART,
                    reasons = reasons.distinct().take(4),
                )
            }
        }
        val rankedTracks = trackHits.sortedWith(
            compareByDescending<SearchHit<Track>> { it.score }
                .thenByDescending { playableByTrackId[it.value.id] == true }
                .thenBy { it.value.title.lowercase() }
                .thenBy { it.value.id }
        ).take(limitTracks)

        // --- Artists --------------------------------------------------------------------------
        val artistHits = ArrayList<SearchHit<Artist>>()
        for (artist in data.artists) {
            val fields = buildList {
                add(FieldInput(artist.name, 1.0, "name"))
                artist.aliases.forEach { alias -> add(FieldInput(alias, 0.94, "alias")) }
                artist.sortName?.takeIf { it.isNotBlank() && !it.equals(artist.name, true) }?.let { add(FieldInput(it, 0.90, "sort name")) }
                if (artist.genres.isNotEmpty()) add(FieldInput(artist.genres.joinToString(" "), 0.50, "genre"))
                if (artist.tags.isNotEmpty()) add(FieldInput(artist.tags.joinToString(" "), 0.45, "tag"))
                artist.area?.takeIf { it.isNotBlank() }?.let { add(FieldInput(it, 0.42, "area")) }
                artist.country?.takeIf { it.isNotBlank() }?.let { add(FieldInput(it, 0.36, "country")) }
                if (artist.members.isNotEmpty()) add(FieldInput(artist.members.joinToString(" "), 0.50, "member"))
                artist.formedYear?.let { add(FieldInput(it.toString(), 0.42, "formed year")) }
                artist.disbandedYear?.let { add(FieldInput(it.toString(), 0.36, "disbanded year")) }
                artist.disambiguation?.takeIf { it.isNotBlank() }?.let { add(FieldInput(it, 0.50, "note")) }
                if (artist.discography.isNotEmpty()) {
                    add(FieldInput(artist.discography.joinToString(" ") { it.title }, 0.66, "discography"))
                }
                artist.bio?.takeIf { it.isNotBlank() }?.let { add(FieldInput(it, 0.24, "bio", allowFuzzy = false)) }
            }
            val match = entityMatch(q, fields) ?: continue
            var score = match.score * 100.0
            if (artist.isEnriched) score += 0.25
            if (score >= MIN_ARTIST_SCORE) {
                artistHits += SearchHit(
                    value = artist,
                    score = score,
                    kind = if (match.exact) MatchKind.EXACT else MatchKind.SMART,
                    reasons = match.reasons.take(4),
                )
            }
        }
        val rankedArtists = artistHits.sortedWith(
            compareByDescending<SearchHit<Artist>> { it.score }
                .thenBy { it.value.name.lowercase() }
                .thenBy { it.value.id }
        ).take(limitArtists)

        // --- Albums ---------------------------------------------------------------------------
        val albumHits = ArrayList<SearchHit<Album>>()
        for (album in data.albums) {
            val fields = buildList {
                add(FieldInput(album.title, 1.0, "title"))
                add(FieldInput(album.artistLine, 0.82, "artist"))
                if (album.genres.isNotEmpty()) add(FieldInput(album.genres.joinToString(" "), 0.48, "genre"))
                if (album.tags.isNotEmpty()) add(FieldInput(album.tags.joinToString(" "), 0.42, "tag"))
                album.label?.takeIf { it.isNotBlank() }?.let { add(FieldInput(it, 0.40, "label", allowFuzzy = false)) }
                album.albumType?.takeIf { it.isNotBlank() }?.let { add(FieldInput(it, 0.34, "type", allowFuzzy = false)) }
                album.year?.let { add(FieldInput(it.toString(), 0.42, "year")) }
                album.description?.takeIf { it.isNotBlank() }?.let { add(FieldInput(it, 0.22, "description", allowFuzzy = false)) }
            }
            val match = entityMatch(q, fields) ?: continue
            var score = match.score * 100.0
            val playableCount = album.trackIds.count { id -> data.track(id)?.let(isPlayable) == true }
            if (playableCount > 0) score += 1.0
            if (album.isEnriched) score += 0.25
            if (score >= MIN_ALBUM_SCORE) {
                albumHits += SearchHit(
                    value = album,
                    score = score,
                    kind = if (match.exact) MatchKind.EXACT else MatchKind.SMART,
                    reasons = match.reasons.take(4),
                )
            }
        }
        // Album richness/dedupe only touches matched albums; cache playable counts so repeated
        // comparator calls don't re-stat the same track files.
        val albumPlayableCache = HashMap<String, Int>()
        val playableCountForAlbum: (Album) -> Int = { album ->
            albumPlayableCache.getOrPut(album.id) {
                album.trackIds.count { id -> playableByTrackId[id] == true || (data.track(id)?.let(isPlayable) == true) }
            }
        }
        val rankedAlbums = dedupeAlbums(albumHits, data, isPlayable, playableCountForAlbum).take(limitAlbums)

        // --- Playlists ------------------------------------------------------------------------
        val playlistHits = ArrayList<SearchHit<Playlist>>()
        for (playlist in data.playlists) {
            val fields = buildList {
                add(FieldInput(playlist.name, 1.0, "playlist name"))
                playlist.description?.takeIf { it.isNotBlank() }?.let { add(FieldInput(it, 0.42, "description", allowFuzzy = false)) }
            }
            val match = entityMatch(q, fields) ?: continue
            var score = match.score * 100.0
            if (playlist.isLiked) score += 0.25
            if (score >= MIN_PLAYLIST_SCORE) {
                playlistHits += SearchHit(
                    value = playlist,
                    score = score,
                    kind = if (match.exact) MatchKind.EXACT else MatchKind.SMART,
                    reasons = match.reasons.take(4),
                )
            }
        }
        val rankedPlaylists = playlistHits.sortedWith(
            compareByDescending<SearchHit<Playlist>> { it.score }
                .thenBy { it.value.name.lowercase() }
                .thenBy { it.value.id }
        ).take(limitPlaylists)

        return UnifiedSearchResults(
            query = rawQuery,
            normalizedQuery = q.norm,
            topResult = pickTopResult(q, rankedTracks, rankedArtists, rankedAlbums, rankedPlaylists),
            tracks = rankedTracks,
            artists = rankedArtists,
            albums = rankedAlbums,
            playlists = rankedPlaylists,
        )
    }

    /** Exposed for tests and diagnostics: a 0..1 text-match score for one field. */
    fun fieldScore(rawQuery: String, rawField: String): Double {
        val q = queryInfo(rawQuery)
        if (q.norm.isEmpty() || rawField.isBlank()) return 0.0
        return matchField(q, FieldInput(rawField, 1.0, "field"))?.score ?: 0.0
    }

    private fun entityMatch(q: QueryInfo, fields: List<FieldInput>): EntityMatch? {
        val nonBlank = fields.filter { it.text.isNotBlank() }
        if (nonBlank.isEmpty()) return null
        val prepared = nonBlank.map { it to preparedText(it.text) }
        val direct = prepared.mapNotNull { (field, text) -> matchPreparedField(q, field, text) }
        val best = direct.maxByOrNull { it.score }
        // Cross-field matching is capped at 0.72, so a stronger single-field match can't be beaten.
        if (best != null && best.score >= 0.72) return EntityMatch(best.score, best.exact, best.reasons)
        // A single-token query can only match within one field, which `direct` already checked.
        if (q.tokens.size <= 1) return best?.let { EntityMatch(it.score, it.exact, it.reasons) }
        val combinedTokens = prepared.flatMap { it.second.tokens }
        if (combinedTokens.isEmpty()) return best?.let { EntityMatch(it.score, it.exact, it.reasons) }
        var sum = 0.0
        var matched = 0
        for (token in q.tokens) {
            val tokenMatch = bestTokenScore(token, combinedTokens, allowFuzzy = true)
            sum += tokenMatch.score
            if (tokenMatch.score >= 0.55) matched++
        }
        val coverage = sum / q.tokens.size
        val allFound = matched == q.tokens.size
        val crossScore = if (allFound && q.tokens.size > 1 && coverage >= 0.72) 0.72 * coverage else 0.0
        return when {
            best == null && crossScore > 0.0 -> EntityMatch(crossScore, exact = false, reasons = listOf("smart match across fields"))
            best == null -> null
            crossScore > best.score -> EntityMatch(crossScore, exact = false, reasons = listOf("smart match across fields") + best.reasons.take(1))
            else -> EntityMatch(best.score, best.exact, best.reasons)
        }
    }

    private fun matchField(q: QueryInfo, field: FieldInput): FieldMatch? =
        matchPreparedField(q, field, preparedText(field.text))

    private fun matchPreparedField(q: QueryInfo, field: FieldInput, prepared: PreparedText): FieldMatch? {
        val normalized = prepared.normalized
        if (normalized.isEmpty()) return null
        val compactField = prepared.compact
        if (normalized == q.norm) return FieldMatch(field.weight, exact = true, reasons = listOf("exact ${field.label}"))
        if (compactField == q.compact) return FieldMatch(field.weight * 0.98, exact = true, reasons = listOf("exact ${field.label} (spacing)"))
        if (q.norm.length >= 2 && normalized.startsWith(q.norm)) {
            return FieldMatch(field.weight * 0.93, exact = true, reasons = listOf("${field.label} starts with query"))
        }
        if (q.norm.length >= 3 && normalized.contains(q.norm)) {
            return FieldMatch(field.weight * 0.86, exact = true, reasons = listOf("${field.label} contains query"))
        }
        val fieldTokens = prepared.tokens
        if (q.tokens.size > 1) {
            // All query words appear in order (allowing prefixes) inside this field.
            var cursor = 0
            var allInOrder = true
            for (qt in q.tokens) {
                var found = false
                while (cursor < fieldTokens.size) {
                    val ft = fieldTokens[cursor]
                    cursor++
                    if (ft.startsWith(qt) || qt.startsWith(ft) && ft.length >= 3) {
                        found = true
                        break
                    }
                }
                if (!found) {
                    allInOrder = false
                    break
                }
            }
            if (allInOrder) return FieldMatch(field.weight * 0.88, exact = true, reasons = listOf("all words in ${field.label}"))
        }
        var sum = 0.0
        var matched = 0
        var allStrong = true
        val words = ArrayList<String>(2)
        for (qt in q.tokens) {
            val tokenMatch = bestTokenScore(qt, fieldTokens, field.allowFuzzy)
            sum += tokenMatch.score
            if (tokenMatch.score >= 0.55) {
                matched++
                if (!tokenMatch.strong) allStrong = false
                if (words.size < 2) words += tokenMatch.reason
            } else {
                allStrong = false
            }
        }
        val coverage = sum / q.tokens.size
        if (matched > 0 && coverage >= 0.62) {
            val exactish = allStrong && matched == q.tokens.size
            val base = if (exactish) 0.84 else 0.80
            return FieldMatch(
                score = field.weight * base * coverage,
                exact = exactish,
                reasons = listOf("${field.label}: " + words.joinToString(", ")),
            )
        }
        if (field.allowFuzzy && q.compact.length >= 4) {
            // Levenshtein >= length difference, so only similarly-sized strings can reach 0.80.
            val maxLen = maxOf(q.compact.length, compactField.length)
            val minLen = minOf(q.compact.length, compactField.length)
            if (maxLen > 0 && minLen * 100 >= maxLen * 80) {
                val similarity = similarity(q.compact, compactField)
                if (similarity >= 0.80) {
                    return FieldMatch(
                        score = field.weight * 0.82 * similarity,
                        exact = false,
                        reasons = listOf("close spelling of ${field.label} (${(similarity * 100).toInt()}%)"),
                    )
                }
            }
        }
        return null
    }

    private fun bestTokenScore(
        queryToken: String,
        fieldTokens: List<String>,
        allowFuzzy: Boolean,
    ): TokenMatch {
        var best = TokenMatch(0.0, "", false)
        for (ft in fieldTokens) {
            if (ft.isEmpty()) continue
            val candidate: TokenMatch = when {
                ft == queryToken -> TokenMatch(1.0, "exact word", strong = true)
                queryToken.length >= 2 && ft.startsWith(queryToken) -> TokenMatch(0.94, "word starts with query", strong = true)
                ft.length >= 3 && queryToken.startsWith(ft) && allowFuzzy -> TokenMatch(0.90, "query starts with word", strong = false)
                queryToken.length >= 3 && ft.contains(queryToken) -> TokenMatch(0.86, "part of word", strong = false)
                allowFuzzy && queryToken.length >= 4 && ft.length >= 3 -> {
                    val qLen = queryToken.length
                    val fLen = ft.length
                    val maxLen = maxOf(qLen, fLen)
                    val minLen = minOf(qLen, fLen)
                    when {
                        // Fast length bounds before the O(n*m) edit distance: Levenshtein is at
                        // least the length difference, and similar-size tokens are needed for 0.74.
                        minLen * 100 >= maxLen * 74 -> {
                            val sim = similarity(queryToken, ft)
                            if (sim >= 0.74) {
                                TokenMatch(0.82 * sim, "close to \"$ft\" (${(sim * 100).toInt()}%)", strong = false)
                            } else if (fLen >= 4 && minLen * 2 >= maxLen) {
                                val querySkeleton = skeletonOf(queryToken)
                                if (querySkeleton.length >= 2 && querySkeleton == skeletonOf(ft)) {
                                    TokenMatch(0.74, "sounds like \"$ft\"", strong = false)
                                } else {
                                    TokenMatch(0.0, "", false)
                                }
                            } else {
                                TokenMatch(0.0, "", false)
                            }
                        }
                        fLen >= 4 && minLen * 2 >= maxLen -> {
                            val querySkeleton = skeletonOf(queryToken)
                            if (querySkeleton.length >= 2 && querySkeleton == skeletonOf(ft)) {
                                TokenMatch(0.74, "sounds like \"$ft\"", strong = false)
                            } else {
                                TokenMatch(0.0, "", false)
                            }
                        }
                        else -> TokenMatch(0.0, "", false)
                    }
                }
                else -> TokenMatch(0.0, "", false)
            }
            if (candidate.score > best.score) best = candidate
        }
        return best
    }

    private fun dedupeAlbums(
        hits: List<SearchHit<Album>>,
        data: AppData,
        isPlayable: (Track) -> Boolean,
        playableCountFor: ((Album) -> Int)? = null,
    ): List<SearchHit<Album>> {
        val merged = LinkedHashMap<String, SearchHit<Album>>()
        for (hit in hits) {
            val key = normalizeText(hit.value.title) + "|" + normalizeText(hit.value.artistLine)
            val previous = merged[key]
            if (previous == null) {
                merged[key] = hit
                continue
            }
            fun playableCount(album: Album): Int = playableCountFor?.invoke(album)
                ?: album.trackIds.count { id -> data.track(id)?.let(isPlayable) == true }
            fun richness(album: Album): Int =
                (if (playableCount(album) > 0) 4 else 0) +
                    (if (!album.coverUrl.isNullOrBlank()) 2 else 0) +
                    album.trackIds.size.coerceAtMost(2) +
                    (if (album.isEnriched) 1 else 0)
            val chooseNew = when {
                hit.score > previous.score + 0.5 -> true
                previous.score > hit.score + 0.5 -> false
                richness(hit.value) > richness(previous.value) -> true
                richness(hit.value) < richness(previous.value) -> false
                else -> hit.value.id < previous.value.id
            }
            merged[key] = if (chooseNew) {
                hit.copy(score = maxOf(hit.score, previous.score), reasons = (hit.reasons + previous.reasons).distinct().take(4))
            } else {
                previous.copy(score = maxOf(hit.score, previous.score), reasons = (previous.reasons + hit.reasons).distinct().take(4))
            }
        }
        return merged.values.sortedWith(
            compareByDescending<SearchHit<Album>> { it.score }
                .thenBy { it.value.title.lowercase() }
                .thenBy { it.value.id }
        )
    }

    private fun pickTopResult(
        q: QueryInfo,
        tracks: List<SearchHit<Track>>,
        artists: List<SearchHit<Artist>>,
        albums: List<SearchHit<Album>>,
        playlists: List<SearchHit<Playlist>>,
    ): TopSearchResult? {
        data class Candidate(val result: TopSearchResult, val weighted: Double, val exactBonus: Double)

        val candidates = ArrayList<Candidate>()
        artists.firstOrNull()?.let { hit ->
            val exactName = normalizeText(hit.value.name) == q.norm
            val bonus = (if (exactName) 30.0 else 0.0) + nameClosenessBonus(q, hit.value.name)
            candidates += Candidate(
                TopSearchResult.ArtistTop(hit.value, hit.score + bonus, hit.kind, hit.reasons),
                hit.score + bonus,
                bonus,
            )
        }
        albums.firstOrNull()?.let { hit ->
            val exactTitle = normalizeText(hit.value.title) == q.norm
            val bonus = (if (exactTitle) 26.0 else 0.0) + nameClosenessBonus(q, hit.value.title)
            candidates += Candidate(
                TopSearchResult.AlbumTop(hit.value, hit.score + bonus, hit.kind, hit.reasons),
                hit.score + bonus,
                bonus,
            )
        }
        playlists.firstOrNull()?.let { hit ->
            val exactName = normalizeText(hit.value.name) == q.norm
            val bonus = (if (exactName) 28.0 else 0.0) + nameClosenessBonus(q, hit.value.name)
            candidates += Candidate(
                TopSearchResult.PlaylistTop(hit.value, hit.score + bonus, hit.kind, hit.reasons),
                hit.score + bonus,
                bonus,
            )
        }
        tracks.firstOrNull()?.let { hit ->
            val exactTitle = normalizeText(hit.value.title) == q.norm
            val bonus = if (exactTitle) 24.0 else 0.0
            candidates += Candidate(
                TopSearchResult.TrackTop(hit.value, hit.score + bonus, hit.kind, hit.reasons),
                hit.score + bonus,
                bonus,
            )
        }
        if (candidates.isEmpty()) return null
        // Highest score wins; tie-break exact full-name hits, then artist > album > playlist > track.
        fun kindOrder(result: TopSearchResult): Int = when (result) {
            is TopSearchResult.ArtistTop -> 0
            is TopSearchResult.AlbumTop -> 1
            is TopSearchResult.PlaylistTop -> 2
            is TopSearchResult.TrackTop -> 3
        }
        return candidates.maxWithOrNull(
            compareBy<Candidate> { it.weighted }
                .thenBy { it.exactBonus }
                .thenByDescending { kindOrder(it.result) }
        )?.result
    }

    /**
     * Slightly favours a named entity (artist, playlist, album) when the whole query is a close
     * spelling of its name, so a typo like "anatema" still surfaces the artist rather than a song
     * that happens to carry the same word. Full exact bonuses remain separate and larger.
     */
    private fun nameClosenessBonus(q: QueryInfo, name: String): Double {
        if (q.tokens.size > 3 || q.compact.length < 4) return 0.0
        val normalized = normalizeText(name)
        if (normalized.isEmpty()) return 0.0
        val sim = similarity(q.compact, compactOf(normalized))
        return if (sim >= 0.82) sim * 10.0 else 0.0
    }

    private fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val maxLength = maxOf(a.length, b.length)
        if (maxLength == 0) return 1.0
        return 1.0 - levenshtein(a, b).toDouble() / maxLength
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + cost,
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }

    private val skeletonCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun skeletonOf(token: String): String {
        skeletonCache[token]?.let { return it }
        val computed = skeleton(token)
        if (skeletonCache.size < 50_000) skeletonCache[token] = computed
        return computed
    }

    /** Rough consonant skeleton used only as a low-confidence typo fallback. */
    private fun skeleton(token: String): String {
        val out = StringBuilder()
        var last = ' '
        for (ch in token) {
            if (ch in "aeiouyhw") continue
            val mapped = when (ch) {
                'c', 'q', 'g' -> 'k'
                'z' -> 's'
                'x' -> 'k'
                'p' -> 'b'
                'd' -> 't'
                'f', 'v' -> 'f'
                else -> ch
            }
            if (mapped != last) {
                out.append(mapped)
                last = mapped
            }
        }
        return out.toString()
    }
}
