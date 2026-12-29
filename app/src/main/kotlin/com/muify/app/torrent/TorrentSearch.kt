package com.muify.app.torrent

import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** Audio quality tier inferred from a torrent release title. */
enum class TorrentQuality(val label: String, val rank: Int) {
    HI_RES("Hi-Res", 5),
    LOSSLESS("Lossless", 4),
    HIGH("High bitrate", 3),
    MP3("MP3", 2),
    OTHER("Other", 1),
    UNKNOWN("Unknown", 0),
}

/** Localized display label for a quality tier; [TorrentQuality.label] stays English for data/tests. */
fun TorrentQuality.localizedLabel(strings: AppStrings): String = when (this) {
    TorrentQuality.HI_RES -> strings["torrent_manager.quality.hi_res"]
    TorrentQuality.LOSSLESS -> strings["torrent_manager.quality.lossless"]
    TorrentQuality.HIGH -> strings["torrent_manager.quality.high"]
    TorrentQuality.MP3 -> strings["torrent_manager.quality.mp3"]
    TorrentQuality.OTHER -> strings["torrent_manager.quality.other"]
    TorrentQuality.UNKNOWN -> strings["torrent_manager.quality.unknown"]
}

data class TorrentSearchHit(
    val id: String,
    val providerId: String,
    val providerName: String,
    val title: String,
    val infoHash: String,
    val magnetUri: String? = null,
    val torrentUrl: String? = null,
    val sizeBytes: Long = 0L,
    val seeders: Int? = null,
    val leechers: Int? = null,
    val quality: TorrentQuality = TorrentQuality.UNKNOWN,
    val sourceUrl: String? = null,
    val publishedAt: Long? = null,
    val category: String = "",
)

data class TorrentSearchState(
    val query: String = "",
    val searching: Boolean = false,
    val hits: List<TorrentSearchHit> = emptyList(),
    val errors: List<String> = emptyList(),
    val searchedAt: Long = 0L,
) {
    val hasSearched: Boolean get() = searchedAt > 0L
}

data class TorrentSearchProviderInfo(
    val id: String,
    val name: String,
    val homepageUrl: String,
)

data class TorrentSearchResult(
    val hits: List<TorrentSearchHit>,
    val errors: List<String>,
)

object TorrentQualityClassifier {
    private val hiRes = Regex("""(?i)\b(24\s*[-/]?\s*(?:bit|\d{2,3})|(?:88|96|176|192)\s*k(?:hz)?|hi-?res|high[- ]resolution|dsd|dsf|dff|dxd|mqa|sacd)\b""")
    private val lossless = Regex("""(?i)\b(flac|alac|ape|wav|pcm|aiff?|lossless|cd rip|cd-rip|eac|cue)\b""")
    private val highBitrate = Regex("""(?i)\b(320|v0|v2|256|aac|m4a|ogg|opus)\b""")
    private val mp3 = Regex("""(?i)\b(mp3|128|192|64\s*kbps)\b""")
    private val videoOrBook = Regex("""(?i)\b(1080p|2160p|720p|x264|x265|bluray|web-?dl|hdtv|dvdrip|epub|mobi|pdf|cbr|cbz)\b""")
    private val suspicious = Regex("""(?i)\.(exe|apk|dmg|msi|bat|cmd|scr|jar|m2v|mpg|mpeg|avi|mkv|mov|wmv|flv|vob|iso)\b|\bdownloader\b|\bcrack(?:ed|s)?\b|\bkeygen\b|\bserial key\b|\btrainer\b""")

    fun isJunk(title: String): Boolean = suspicious.containsMatchIn(title)

    /** Classifies a release title as Hi-Res, lossless, high-bitrate, MP3 or other. */
    fun classify(title: String): TorrentQuality {
        val text = title.replace('_', ' ')
        return when {
            suspicious.containsMatchIn(text) -> TorrentQuality.OTHER
            hiRes.containsMatchIn(text) -> TorrentQuality.HI_RES
            lossless.containsMatchIn(text) -> TorrentQuality.LOSSLESS
            videoOrBook.containsMatchIn(text) -> TorrentQuality.OTHER
            Regex("""(?i)\bmp3\b""").containsMatchIn(text) -> TorrentQuality.MP3
            highBitrate.containsMatchIn(text) -> TorrentQuality.HIGH
            mp3.containsMatchIn(text) -> TorrentQuality.MP3
            else -> TorrentQuality.UNKNOWN
        }
    }

    fun qualityScore(quality: TorrentQuality): Int = when (quality) {
        TorrentQuality.HI_RES -> 10000
        TorrentQuality.LOSSLESS -> 8000
        TorrentQuality.HIGH -> 5000
        TorrentQuality.MP3 -> 2500
        TorrentQuality.UNKNOWN -> 1000
        TorrentQuality.OTHER -> 100
    }

    /** Higher is better: quality tier first, then seeders, then release completeness hints. */
    fun score(hit: TorrentSearchHit): Int {
        var score = qualityScore(hit.quality)
        score += (hit.seeders ?: 0).coerceIn(0, 300) * 4
        score += (hit.leechers ?: 0).coerceIn(0, 100)
        val lower = hit.title.lowercase()
        if (lower.contains("discography") || lower.contains("anthology") || lower.contains("collection")) score += 120
        if (lower.contains("complete") || lower.contains("full album")) score += 60
        if (hit.sizeBytes in 1..(80L * 1024 * 1024)) score -= 80
        if (hit.providerId == TorrentsCsvProvider.ID && hit.seeders != null) score += 40
        return score
    }

    fun rank(hits: List<TorrentSearchHit>): List<TorrentSearchHit> {
        val seen = HashSet<String>()
        return hits.filter { hit ->
            if (hit.quality == TorrentQuality.OTHER || isJunk(hit.title)) return@filter false
            val key = hit.infoHash.lowercase().ifBlank { hit.id }
            seen.add(key)
        }.sortedWith(
            compareByDescending<TorrentSearchHit> { score(it) }
                .thenByDescending { it.seeders ?: 0 }
                .thenBy { it.title.lowercase() },
        )
    }
}

/**
 * Music-focused public torrent search. Merges Torrents-CSV (seeder counts + structured JSON),
 * BT4G (DHT search RSS with magnet links) Knaben (tracker meta-search HTML) and The Pirate Bay (apibay JSON), runs an extra lossless-oriented query, deduplicates by
 * info hash and ranks Hi-Res / lossless releases first. No torrent catalogue is bundled in Muify.
 */
class TorrentSearchAggregator(
    private val client: OkHttpClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val stringsProvider: () -> AppStrings = { stringsFor(AppLanguage.EN) },
) {
    private val strings get() = stringsProvider()

    val providers: List<TorrentSearchProviderInfo> = listOf(
        TorrentsCsvProvider.INFO,
        Bt4gProvider.INFO,
        KnabenProvider.INFO,
        PirateBayProvider.INFO,
    )

    private data class CacheEntry(val result: TorrentSearchResult, val at: Long)
    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val json = Json { ignoreUnknownKeys = true }
    private val searchClient: OkHttpClient = client.newBuilder()
        .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(9, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    suspend fun search(rawQuery: String, limit: Int = 40): TorrentSearchResult = withContext(io) {
        val query = rawQuery.trim().replace(Regex("\\s+"), " ")
        if (query.isBlank()) return@withContext TorrentSearchResult(emptyList(), emptyList())
        val cacheKey = "${strings.language}:${query.lowercase()}"
        cache[cacheKey]?.let { entry ->
            if (now() - entry.at < CACHE_TTL_MS) return@withContext entry.result
        }

        val queries = buildList {
            add(query)
            if (!containsQualityKeyword(query)) add("$query flac")
        }
        val errors = ArrayList<String>()
        val allHits = ArrayList<TorrentSearchHit>()
        coroutineScope {
            val jobs = buildList {
                for (target in queries) {
                    add(async {
                        runCatching { searchTorrentsCsv(target) }
                            .onFailure { errors += providerError("Torrents-CSV", it) }
                            .getOrDefault(emptyList())
                    })
                    add(async {
                        runCatching { searchBt4g(target) }
                            .onFailure { errors += providerError("BT4G", it) }
                            .getOrDefault(emptyList())
                    })
                    add(async {
                        runCatching { searchKnaben(target) }
                            .onFailure { errors += providerError("Knaben", it) }
                            .getOrDefault(emptyList())
                    })
                    add(async {
                        runCatching { searchPirateBay(target) }
                            .onFailure { errors += providerError("The Pirate Bay", it) }
                            .getOrDefault(emptyList())
                    })
                }
            }
            jobs.awaitAll().forEach { allHits += it }
        }
        val ranked = TorrentQualityClassifier.rank(allHits).take(limit)
        val result = TorrentSearchResult(hits = ranked, errors = errors.distinct())
        cache[cacheKey] = CacheEntry(result, now())
        result
    }

    private fun providerError(providerName: String, error: Throwable): String =
        strings.format("torrent_manager.search.provider_error", providerName, friendlyError(error))

    private fun friendlyError(error: Throwable): String {
        val message = error.message.orEmpty()
        return when {
            message.contains("HTTP", ignoreCase = true) -> message
            message.contains("timeout", ignoreCase = true) -> strings["torrent_manager.search.timed_out"]
            message.contains("empty response", ignoreCase = true) -> strings["torrent_manager.search.empty_response"]
            message.contains("response too large", ignoreCase = true) -> strings["torrent_manager.search.too_large"]
            message.contains("resolve", ignoreCase = true) || message.contains("Failed to connect", ignoreCase = true) ->
                strings["torrent_manager.search.no_connection"]
            message.isNotBlank() -> message.take(100)
            else -> strings["torrent_manager.search.unavailable"]
        }
    }

    private fun get(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Muify/0.1 (Android; music player)")
            .header("Accept", "application/json, application/rss+xml, application/xml, text/xml, */*")
            .build()
        searchClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("empty response")
            if (body.contentLength() > MAX_RESPONSE_BYTES) throw IOException("response too large")
            val bytes = body.byteStream().use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_RESPONSE_BYTES) throw IOException("response too large")
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        }
    }

    private fun searchTorrentsCsv(query: String): List<TorrentSearchHit> {
        val url = "https://torrents-csv.com/service/search?q=" + encode(query) + "&size=25"
        val body = get(url)
        return TorrentsCsvParser.parse(body) { now() }
    }

    private fun searchBt4g(query: String): List<TorrentSearchHit> {
        val url = "https://bt4gprx.com/search?q=" + encode(query) + "&page=rss"
        val body = get(url)
        return Bt4gRssParser.parse(body) { now() }
    }

    private fun searchKnaben(query: String): List<TorrentSearchHit> {
        val url = "https://knaben.org/search/" + encode(query)
        val body = get(url)
        return KnabenHtmlParser.parse(body)
    }

    private fun searchPirateBay(query: String): List<TorrentSearchHit> {
        val url = "https://apibay.org/q.php?q=" + encode(query) + "&cat=100"
        val body = get(url)
        return ApibayJsonParser.parse(body)
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun containsQualityKeyword(query: String): Boolean =
        Regex("""(?i)\b(flac|alac|wav|lossless|hi-?res|24bit|24-bit|24/96|24-96|24/192|dsd|mp3|320|aac|ogg|opus)\b""")
            .containsMatchIn(query)

    companion object {
        private const val CACHE_TTL_MS = 5 * 60 * 1000L
        private const val MAX_RESPONSE_BYTES = 6 * 1024 * 1024
        val PUBLIC_TRACKERS = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://open.demonii.com:1337/announce",
            "udp://exodus.desync.com:6969/announce",
            "udp://tracker.dler.org:6969/announce",
        )

        fun buildMagnet(infoHash: String, name: String): String {
            val encodedName = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
            return buildString {
                append("magnet:?xt=urn:btih:").append(infoHash)
                append("&dn=").append(encodedName)
                PUBLIC_TRACKERS.forEach { tracker ->
                    append("&tr=").append(URLEncoder.encode(tracker, "UTF-8"))
                }
            }
        }
    }
}

object TorrentsCsvProvider {
    const val ID = "torrents_csv"
    val INFO = TorrentSearchProviderInfo(ID, "Torrents-CSV", "https://torrents-csv.com")
}

object Bt4gProvider {
    const val ID = "bt4g"
    val INFO = TorrentSearchProviderInfo(ID, "BT4G", "https://bt4gprx.com")
}

object KnabenProvider {
    const val ID = "knaben"
    val INFO = TorrentSearchProviderInfo(ID, "Knaben", "https://knaben.org")
}

object PirateBayProvider {
    const val ID = "thepiratebay"
    val INFO = TorrentSearchProviderInfo(ID, "The Pirate Bay", "https://thepiratebay.org")
}

/** Parses the keyless apibay.org JSON API (filtered to Audio category 100). */
object ApibayJsonParser {
    @Serializable
    private data class Entry(
        val id: String = "",
        val name: String = "",
        val info_hash: String = "",
        val leechers: String = "",
        val seeders: String = "",
        val size: String = "",
        val added: String = "",
        val category: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(body: String): List<TorrentSearchHit> {
        val entries = runCatching { json.decodeFromString<List<Entry>>(body) }.getOrNull() ?: return emptyList()
        return entries.mapNotNull { entry ->
            if (entry.id == "0" || entry.id.isBlank()) return@mapNotNull null
            val hash = entry.info_hash.trim().lowercase()
            val name = entry.name.trim()
            if (hash.length != 40 || hash.any { it !in '0'..'9' && it !in 'a'..'f' } || name.isBlank()) return@mapNotNull null
            if (entry.category.isNotBlank() && !entry.category.startsWith("1")) return@mapNotNull null
            TorrentSearchHit(
                id = PirateBayProvider.ID + ":" + hash,
                providerId = PirateBayProvider.ID,
                providerName = PirateBayProvider.INFO.name,
                title = name,
                infoHash = hash,
                magnetUri = TorrentSearchAggregator.buildMagnet(hash, name),
                sizeBytes = entry.size.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                seeders = entry.seeders.toIntOrNull(),
                leechers = entry.leechers.toIntOrNull(),
                quality = TorrentQualityClassifier.classify(name),
                sourceUrl = "https://thepiratebay.org/description.php?id=" + entry.id,
                publishedAt = entry.added.toLongOrNull()?.takeIf { it > 0L }?.times(1000L),
                category = "Audio",
            )
        }
    }
}

object TorrentsCsvParser {
    @Serializable
    private data class Feed(val torrents: List<Entry> = emptyList())

    @Serializable
    private data class Entry(
        val infohash: String = "",
        val name: String = "",
        val size_bytes: Long = 0L,
        val created_unix: Long = 0L,
        val seeders: Int? = null,
        val leechers: Int? = null,
        val completed: Int? = null,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(body: String, now: () -> Long = { System.currentTimeMillis() }): List<TorrentSearchHit> {
        val feed = runCatching { json.decodeFromString<Feed>(body) }.getOrNull() ?: return emptyList()
        val nowSec = now() / 1000L
        return feed.torrents.mapNotNull { entry ->
            val hash = entry.infohash.trim().lowercase()
            val name = entry.name.trim()
            if (hash.length != 40 || hash.any { it !in '0'..'9' && it !in 'a'..'f' } || name.isBlank()) return@mapNotNull null
            TorrentSearchHit(
                id = TorrentsCsvProvider.ID + ":" + hash,
                providerId = TorrentsCsvProvider.ID,
                providerName = TorrentsCsvProvider.INFO.name,
                title = name,
                infoHash = hash,
                magnetUri = TorrentSearchAggregator.buildMagnet(hash, name),
                sizeBytes = entry.size_bytes.coerceAtLeast(0L),
                seeders = entry.seeders,
                leechers = entry.leechers,
                quality = TorrentQualityClassifier.classify(name),
                publishedAt = entry.created_unix.takeIf { it in 1..nowSec }?.times(1000L),
            )
        }
    }
}

object Bt4gRssParser {
    private val itemRegex = Regex("""<item>(.*?)</item>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val titleRegex = Regex("""<title>(.*?)</title>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val linkRegex = Regex("""<link>(.*?)</link>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val guidRegex = Regex("""<guid[^>]*>(.*?)</guid>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val descriptionRegex = Regex("""<description>(.*?)</description>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val hashRegex = Regex("""(?i)\b([a-f0-9]{40})\b""")
    private val sizeRegex = Regex("""(?i)(\d+(?:[.,]\d+)?)\s*(TB|GB|MB|KB|TiB|GiB|MiB|KiB)\b""")
    private val pubDateRegex = Regex("""<pubDate>(.*?)</pubDate>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

    fun parse(body: String, now: () -> Long = { System.currentTimeMillis() }): List<TorrentSearchHit> {
        val items = itemRegex.findAll(body)
        val hits = ArrayList<TorrentSearchHit>()
        for (match in items) {
            val item = match.groupValues[1]
            val title = xmlUnescape(titleRegex.find(item)?.groupValues?.getOrNull(1).orEmpty())
                .replace(Regex("<!\\[CDATA\\[(.*?)]]>", RegexOption.DOT_MATCHES_ALL), "$1")
                .trim()
            val magnet = xmlUnescape(linkRegex.find(item)?.groupValues?.getOrNull(1).orEmpty()).trim()
            if (!magnet.startsWith("magnet:", ignoreCase = true)) continue
            val hash = hashRegex.find(magnet)?.groupValues?.getOrNull(1)?.lowercase()
                ?: hashRegex.find(item)?.groupValues?.getOrNull(1)?.lowercase()
                ?: continue
            if (title.isBlank()) continue
            val descriptionRaw = descriptionRegex.find(item)?.groupValues?.getOrNull(1).orEmpty()
            val description = stripCdata(descriptionRaw)
            val segments = description.split(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE))
                .map { xmlUnescape(stripTags(it)).trim() }
                .filter { it.isNotEmpty() }
            val category = segments.firstOrNull { segment ->
                segment.equals("Audio", true) || segment.equals("Video", true) || segment.equals("Music", true) ||
                    segment.equals("Applications", true) || segment.equals("Games", true) ||
                    segment.equals("Books", true) || segment.equals("Other", true)
            }.orEmpty()
            if (category.isNotBlank() && !category.equals("Audio", true) && !category.equals("Music", true) && !category.equals("Other", true)) {
                continue
            }
            val sizeBytes = sizeRegex.find(description)?.let { sizeMatch ->
                val number = sizeMatch.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let null
                val unit = sizeMatch.groupValues[2].uppercase()
                val multiplier = when (unit) {
                    "TB", "TIB" -> 1024.0 * 1024 * 1024 * 1024
                    "GB", "GIB" -> 1024.0 * 1024 * 1024
                    "MB", "MIB" -> 1024.0 * 1024
                    else -> 1024.0
                }
                (number * multiplier).toLong()
            } ?: 0L
            val sourceUrl = xmlUnescape(guidRegex.find(item)?.groupValues?.getOrNull(1).orEmpty()).trim().takeIf { it.startsWith("http") }
            val publishedAt = parsePubDate(pubDateRegex.find(item)?.groupValues?.getOrNull(1).orEmpty())
            hits += TorrentSearchHit(
                id = Bt4gProvider.ID + ":" + hash,
                providerId = Bt4gProvider.ID,
                providerName = Bt4gProvider.INFO.name,
                title = title,
                infoHash = hash,
                magnetUri = magnet,
                sizeBytes = sizeBytes,
                quality = TorrentQualityClassifier.classify(title),
                sourceUrl = sourceUrl,
                publishedAt = publishedAt,
                category = category,
            )
        }
        return hits
    }

    private fun stripCdata(value: String): String {
        val match = Regex("<!\\[CDATA\\[(.*?)]]>", RegexOption.DOT_MATCHES_ALL).find(value)
        return match?.groupValues?.getOrNull(1) ?: value
    }

    private fun stripTags(value: String): String = value.replace(Regex("<[^>]+>"), " ")

    private fun xmlUnescape(value: String): String = decodeNumericEntities(
        value
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&amp;", "&"),
    )

    private fun parsePubDate(raw: String): Long? = runCatching {
        val cleaned = raw.replace(Regex(",\\s*"), ", ").replace(Regex("""\s+"""), " ").trim()
        java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", java.util.Locale.US).parse(cleaned)?.time
    }.getOrNull()
}


/** Parses Knaben.org search result rows (aggregates several public trackers, embeds magnet links). */
object KnabenHtmlParser {
    private val rowRegex = Regex("""<tr[^>]*data-id="([^"]+)"[^>]*>(.*?)</tr>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val cellRegex = Regex("""<td[^>]*>(.*?)</td>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val titleLinkRegex = Regex("""<a[^>]*title="([^"]+)"[^>]*href="(magnet:[^"]+)"""", setOf(RegexOption.IGNORE_CASE))
    private val bytesRegex = Regex("""title="(\d+)\s+Bytes"""", RegexOption.IGNORE_CASE)
    private val hashRegex = Regex("""(?i)btih:([a-f0-9]{40})""")

    fun parse(body: String): List<TorrentSearchHit> {
        val hits = ArrayList<TorrentSearchHit>()
        for (row in rowRegex.findAll(body)) {
            val dataId = row.groupValues[1].trim().lowercase()
            val cells = cellRegex.findAll(row.groupValues[2]).map { it.groupValues[1] }.toList()
            if (cells.size < 6) continue
            val categoryHtml = cells[0]
            val categories = stripTags(categoryHtml)
            if (!Regex("""(?i)\b(audio|music)\b""").containsMatchIn(categories)) continue
            val titleCell = cells[1]
            val link = titleLinkRegex.find(titleCell) ?: continue
            val title = htmlUnescape(link.groupValues[1]).trim()
            val magnet = htmlUnescape(link.groupValues[2]).trim()
            if (title.isBlank() || !magnet.startsWith("magnet:", ignoreCase = true)) continue
            val hash = dataId.takeIf { it.length == 40 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
                ?: hashRegex.find(magnet)?.groupValues?.getOrNull(1)?.lowercase()
                ?: continue
            val sizeBytes = bytesRegex.find(cells[2])?.groupValues?.getOrNull(1)?.toLongOrNull()
                ?: parseHumanSize(stripTags(cells[2])) ?: 0L
            val seeders = stripTags(cells[4]).trim().toIntOrNull()
            val leechers = stripTags(cells[5]).trim().toIntOrNull()
            val source = stripTags(cells.getOrNull(6).orEmpty()).trim().takeIf { it.isNotBlank() }
            hits += TorrentSearchHit(
                id = KnabenProvider.ID + ":" + hash,
                providerId = KnabenProvider.ID,
                providerName = KnabenProvider.INFO.name,
                title = title,
                infoHash = hash,
                magnetUri = magnet,
                sizeBytes = sizeBytes,
                seeders = seeders,
                leechers = leechers,
                quality = TorrentQualityClassifier.classify(title),
                category = categories.trim().replace(Regex("\\s+"), " ").take(40),
                sourceUrl = source?.let { "https://knaben.org" },
            )
        }
        return hits
    }

    private fun parseHumanSize(text: String): Long? {
        val size = Regex("""(?i)(\d+(?:[.,]\d+)?)\s*(TB|GB|MB|KB|TiB|GiB|MiB|KiB)""").find(text) ?: return null
        val number = size.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val unit = size.groupValues[2].uppercase()
        val mult = when (unit) {
            "TB", "TIB" -> 1024.0 * 1024 * 1024 * 1024
            "GB", "GIB" -> 1024.0 * 1024 * 1024
            "MB", "MIB" -> 1024.0 * 1024
            else -> 1024.0
        }
        return (number * mult).toLong()
    }

    private fun stripTags(value: String): String = htmlUnescape(value.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()

    private fun htmlUnescape(value: String): String = decodeNumericEntities(
        value
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&amp;", "&"),
    )
}

private val NUMERIC_ENTITY = Regex("""&#(x?)([0-9a-fA-F]+);""", RegexOption.IGNORE_CASE)

/** Decodes decimal/hex HTML numeric entities such as &#039; or &#x27;. */
private fun decodeNumericEntities(value: String): String = NUMERIC_ENTITY.replace(value) { match ->
    val radix = if (match.groupValues[1].isEmpty()) 10 else 16
    val code = match.groupValues[2].toIntOrNull(radix)
    if (code == null || !Character.isValidCodePoint(code)) match.value else String(Character.toChars(code))
}
