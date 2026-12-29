package com.muify.app.download

import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.Track
import com.muify.app.search.MatchVerdict
import com.muify.app.search.RankedCandidate
import com.muify.app.search.SmartTrackMatcher
import com.muify.app.search.TrackIdentity
import com.muify.app.search.TrackMatchResult
import com.muify.app.source.ArchiveItem
import com.muify.app.source.InternetArchiveSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * A downloadable candidate found in a licensed discovery source, with the metadata match that
 * justifies pinning it to a specific local track.
 */
data class LegalSourceMatch(
    val providerId: String,
    val itemIdentifier: String = "",
    val archiveTrack: Track,
    val itemTitle: String,
    val itemCreator: String,
    val itemLicenseLabel: String,
    val itemLicenseUrl: String?,
    val itemPageUrl: String,
    val match: TrackMatchResult,
) {
    val pinAllowed: Boolean get() = match.pinAllowed
}

data class SourceSearchState(
    val trackId: String? = null,
    val searching: Boolean = false,
    val matches: List<LegalSourceMatch> = emptyList(),
    val error: String? = null,
    val searchedAt: Long = 0L,
) {
    val hasExactMatch: Boolean get() = matches.any { it.pinAllowed }
}

/**
 * Finds downloadable copies of a track in Muify's licensed catalogues and pins them using
 * [SmartTrackMatcher]. Right now Internet Archive's Creative Commons / public-domain netlabels
 * are the active full-length source; the resolver never searches unofficial bots, streaming
 * rippers, or copyrighted catalogues that Muify is not licensed to download from.
 *
 * A candidate is considered "pinned" only when title, primary artist, duration and version
 * identity agree (or an ISRC/MBID proves the exact recording). Remixes, live/acoustic/demo
 * versions, covers and different artists are rejected.
 */
class LegalSourceResolver(
    private val archive: InternetArchiveSource,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val stringsProvider: () -> AppStrings = { stringsFor(AppLanguage.EN) },
) {
    private val strings get() = stringsProvider()
    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<LegalSourceMatch>>()

    suspend fun findMatches(
        track: Track,
        limit: Int = 5,
        permissiveOnly: Boolean = true,
    ): List<LegalSourceMatch> = withContext(io) {
        val target = SmartTrackMatcher.fromTrack(track)
        if (target.title.isBlank()) return@withContext emptyList()
        val cacheKey = "${track.id}|${target.title}|${target.artists.firstOrNull()}|${target.durationMs}|perm=$permissiveOnly"
        cache[cacheKey]?.let { cached -> return@withContext cached.take(limit) }
        val title = searchTitle(target.title)
        val artist = track.artists.firstOrNull()?.name?.trim().orEmpty()
        val queries = buildList {
            if (title.isNotBlank() && artist.isNotBlank()) add("$title $artist")
            if (artist.isNotBlank()) add(artist)
            if (title.isNotBlank()) add(title)
        }.distinctBy { it.lowercase() }.take(3)

        val identifiers = LinkedHashSet<String>()
        for (query in queries) {
            val hits = runCatching { archive.search(query, permissiveOnly = permissiveOnly, rows = 8) }.getOrNull().orEmpty()
            for (hit in hits) {
                // Skip obviously unrelated releases before spending requests on metadata.
                if (!looksRelevant(hit.title, hit.creator, target, artist)) continue
                identifiers += hit.identifier
                if (identifiers.size >= MAX_ITEMS) break
            }
            if (identifiers.size >= MAX_ITEMS) break
        }
        if (identifiers.isEmpty()) {
            cache[cacheKey] = emptyList()
            return@withContext emptyList()
        }

        // Metadata fetches are independent; keep them modest and tolerate individual failures.
        val items: List<ArchiveItem> = coroutineScope {
            identifiers.take(MAX_ITEMS).map { identifier ->
                async { runCatching { archive.item(identifier) }.getOrNull() }
            }.awaitAll().filterNotNull()
        }

        val candidates = ArrayList<LegalSourceMatch>()
        for (item in items) {
            if (!InternetArchiveSource.isAllowedLicense(item.licenseUrl, permissiveOnly = permissiveOnly)) continue
            for (archiveTrack in item.tracks) {
                val archiveIdentity = TrackIdentity(
                    title = archiveTrack.title,
                    artists = archiveTrack.artists.map { it.name },
                    albumTitle = item.title,
                    durationMs = archiveTrack.durationMs,
                    year = item.year ?: archiveTrack.year,
                    trackNumber = archiveTrack.trackNumber,
                )
                val match = SmartTrackMatcher.match(target, archiveIdentity)
                if (match.verdict == MatchVerdict.REJECT) continue
                // A candidate must at least be potentially pinnable; low-evidence titles are noise.
                if (!match.pinAllowed && match.score < 85) continue
                candidates += LegalSourceMatch(
                    providerId = "internet_archive",
                    itemIdentifier = item.identifier,
                    archiveTrack = archiveTrack,
                    itemTitle = item.title,
                    itemCreator = item.creator,
                    itemLicenseLabel = item.licenseLabel,
                    itemLicenseUrl = item.licenseUrl,
                    itemPageUrl = item.pageUrl,
                    match = match,
                )
            }
        }

        // Deduplicate identical downloadable files and sort the strongest pin first.
        val result = candidates
            .distinctBy { it.archiveTrack.downloadUrl ?: it.archiveTrack.id }
            .sortedWith(
                compareByDescending<LegalSourceMatch> { it.pinAllowed }
                    .thenByDescending { it.match.score }
                    .thenByDescending { it.match.confidence }
                    .thenBy { it.archiveTrack.title.lowercase() },
            )
            .take(limit)
        cache[cacheKey] = result
        result
    }

    suspend fun findBest(track: Track, permissiveOnly: Boolean = true): LegalSourceMatch? =
        findMatches(track, limit = 5, permissiveOnly = permissiveOnly).firstOrNull { it.pinAllowed }

    /**
     * Cheap pre-filter: a candidate item must mention the artist or share most title words before
     * we fetch its metadata. Prevents unrelated search hits from ever being considered.
     */
    private fun looksRelevant(itemTitle: String, itemCreator: String, target: TrackIdentity, artist: String): Boolean {
        val haystack = normalize(itemTitle + " " + itemCreator)
        val artistNorm = normalize(artist)
        if (artistNorm.length >= 3) {
            val artistTokens = artistNorm.split(' ').filter { it.length >= 3 }
            if (haystack.contains(artistNorm)) return true
            if (artistTokens.isNotEmpty() && artistTokens.all { haystack.contains(it) }) return true
        }
        val titleTokens = normalize(searchTitle(target.title)).split(' ').filter { it.length >= 3 && it !in STOP_WORDS }
        if (titleTokens.isNotEmpty()) {
            val titleHay = normalize(itemTitle)
            val present = titleTokens.count { titleHay.contains(it) }
            if (present.toDouble() / titleTokens.size >= 0.6) return true
        }
        // Unknown artist/title metadata: lean toward checking rather than silently missing a match.
        return artistNorm.isBlank() && titleTokens.isEmpty()
    }

    private fun normalize(value: String): String =
        java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun searchTitle(raw: String): String {
        var title = raw
        title = title.replace(Regex("""[\(\[][^)\]]*(remaster|live|acoustic|demo|remix|edit|version|deluxe|edition|bonus|mono)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), " ")
        title = title.replace(Regex("""\s+[-–—]\s+(remastered|remaster|live|acoustic|demo|remix|radio edit|single edit|studio version|acoustic version|live version).*$""", RegexOption.IGNORE_CASE), "")
        title = title.replace(Regex("""\s+(feat\.?|ft\.?|featuring)\s+.+$""", RegexOption.IGNORE_CASE), "")
        return title.replace(Regex("""\s+"""), " ").trim().take(80)
    }

    companion object {
        private const val MAX_ITEMS = 6
        private val STOP_WORDS = setOf("the", "and", "with", "from", "into", "part", "version", "remastered", "remaster", "original", "edit")
    }
}
