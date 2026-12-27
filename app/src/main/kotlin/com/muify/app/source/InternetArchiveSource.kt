package com.muify.app.source

import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.model.ArtistRef
import com.muify.app.model.stableId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

data class ArchiveSearchItem(
    val identifier: String,
    val title: String,
    val creator: String,
    val year: Int?,
    val licenseUrl: String?,
    val licenseLabel: String,
    val coverUrl: String,
    val downloads: Long,
    val pageUrl: String,
)

data class ArchiveItem(
    val identifier: String,
    val title: String,
    val creator: String,
    val description: String,
    val year: Int?,
    val licenseUrl: String?,
    val licenseLabel: String,
    val coverUrl: String,
    val pageUrl: String,
    val tracks: List<Track>,
    val truncated: Boolean = false,
)

class ArchiveException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Keyless Internet Archive client: searches Creative Commons netlabels / Free Music Archive items
 * and resolves full-length MP3 downloads. Only public, documented endpoints are used.
 */
class InternetArchiveSource(
    private val client: OkHttpClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val itemCache = ConcurrentHashMap<String, ArchiveItem>()

    suspend fun search(
        query: String,
        permissiveOnly: Boolean = true,
        rows: Int = 24,
        page: Int = 1,
    ): List<ArchiveSearchItem> = withContext(io) {
        val cleaned = cleanQuery(query)
        if (cleaned.isBlank()) return@withContext emptyList()

        val licenseClause = if (permissiveOnly) {
            " AND licenseurl:(*creativecommons.org* OR *publicdomain*) AND -licenseurl:(*nc* OR *nd*)"
        } else {
            " AND licenseurl:(*creativecommons.org* OR *publicdomain*)"
        }
        val lucene = "mediatype:audio AND collection:netlabels AND format:(MP3)" +
            licenseClause +
            " AND (title:($cleaned) OR creator:($cleaned) OR subject:($cleaned))"

        val url = "https://archive.org/advancedsearch.php".toHttpUrl().newBuilder()
            .addQueryParameter("q", lucene)
            .addQueryParameter("fl[]", "identifier")
            .addQueryParameter("fl[]", "title")
            .addQueryParameter("fl[]", "creator")
            .addQueryParameter("fl[]", "year")
            .addQueryParameter("fl[]", "licenseurl")
            .addQueryParameter("fl[]", "downloads")
            .addQueryParameter("sort[]", "downloads desc")
            .addQueryParameter("rows", rows.coerceIn(1, 50).toString())
            .addQueryParameter("page", page.coerceAtLeast(1).toString())
            .addQueryParameter("output", "json")
            .build()

        val root = getJson(url.toString(), "search")
        val docs = (root["response"] as? JsonObject)?.get("docs") as? JsonArray ?: JsonArray(emptyList())
        docs.mapNotNull { element ->
            val doc = element as? JsonObject ?: return@mapNotNull null
            val identifier = doc.text("identifier")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val creator = doc.text("creator")?.takeIf { it.isNotBlank() } ?: "Various Artists"
            val licenseUrl = doc.text("licenseurl")?.takeIf { it.isNotBlank() }
            if (!isAllowedLicense(licenseUrl, permissiveOnly)) return@mapNotNull null
            ArchiveSearchItem(
                identifier = identifier,
                title = cleanText(doc.text("title") ?: identifier),
                creator = cleanText(creator),
                year = parseYear(doc.text("year") ?: doc.text("date")),
                licenseUrl = licenseUrl,
                licenseLabel = licenseLabel(licenseUrl),
                coverUrl = coverUrl(identifier),
                downloads = doc.text("downloads")?.toDoubleOrNull()?.toLong() ?: 0L,
                pageUrl = "https://archive.org/details/$identifier",
            )
        }
    }

    suspend fun item(identifier: String): ArchiveItem = withContext(io) {
        itemCache[identifier]?.let { return@withContext it }
        val url = "https://archive.org/metadata/".toHttpUrl().newBuilder()
            .addPathSegment(identifier)
            .build()
        val root = getJson(url.toString(), "item")
        val metadata = root["metadata"] as? JsonObject ?: throw ArchiveException("This Internet Archive item has no metadata.")
        val files = root["files"] as? JsonArray ?: JsonArray(emptyList())

        val itemTitle = cleanText(metadata.text("title") ?: identifier)
        val creatorRaw = metadata.text("creator")
            ?: (files.firstOrNull { (it as? JsonObject)?.text("artist") != null } as? JsonObject)?.text("artist")
            ?: "Various Artists"
        val creator = cleanText(creatorRaw)
        val licenseUrl = metadata.text("licenseurl")?.takeIf { it.isNotBlank() }
        val licenseLabel = licenseLabel(licenseUrl)
        val year = parseYear(metadata.text("year") ?: metadata.text("date"))
        val pageUrl = "https://archive.org/details/$identifier"
        val cover = coverUrl(identifier)

        data class Candidate(val file: JsonObject, val name: String, val size: Long, val order: Int)

        val candidates = ArrayList<Candidate>()
        files.forEachIndexed { index, element ->
            val file = element as? JsonObject ?: return@forEachIndexed
            val name = file.text("name")?.takeIf { it.isNotBlank() } ?: return@forEachIndexed
            if (!name.endsWith(".mp3", ignoreCase = true)) return@forEachIndexed
            if (name.startsWith("__") || name.contains("spectrogram", ignoreCase = true)) return@forEachIndexed
            val format = file.text("format").orEmpty()
            if (format.contains("64Kbps", true) || format.contains("32Kbps", true) || format.contains("16Kbps", true)) return@forEachIndexed
            if (name.contains("_64kb", true) || name.contains("_32kb", true)) return@forEachIndexed
            val size = file.text("size")?.toLongOrNull() ?: 0L
            if (size in 1 until MIN_TRACK_BYTES) return@forEachIndexed
            val order = parseTrackNumber(file.text("track")) ?: (index + 1)
            candidates += Candidate(file, name, size, order)
        }

        // Collapse duplicate encodes of the same track (original + _vbr / bitrate variants), keeping
        // the largest file. Prefer track number + title when IA provides them, else the base name.
        val deduped = candidates
            .groupBy { c ->
                val trackNo = parseTrackNumber(c.file.text("track"))
                val titleKey = c.file.text("title")?.lowercase()?.filter { it.isLetterOrDigit() }
                if (trackNo != null && !titleKey.isNullOrBlank()) {
                    "t$trackNo:$titleKey"
                } else {
                    c.name.substringBeforeLast('.')
                        .lowercase()
                        .replace(Regex("(_vbr|_128|_256|_320|_hifi|_64|_32|_lofi)$"), "")
                        .replace(Regex("[ _-]"), "")
                }
            }
            .values
            .map { group -> group.maxByOrNull { it.size }!! }
            .sortedWith(compareBy<Candidate> { it.order }.thenBy { it.name.lowercase() })

        val truncated = deduped.size > MAX_TRACKS
        val chosen = deduped.take(MAX_TRACKS)

        val tracks = chosen.mapIndexed { index, candidate ->
            val file = candidate.file
            val rawTitle = file.text("title")?.takeIf { it.isNotBlank() }
            val fallbackTitle = titleFromFileName(candidate.name, creator)
            val title = cleanText(rawTitle ?: fallbackTitle)
            val fileArtist = cleanText(file.text("artist")?.takeIf { it.isNotBlank() } ?: creator)
            val durationMs = parseLengthMs(file.text("length"))
            val fileTrack = parseTrackNumber(file.text("track")) ?: (index + 1)
            val downloadUrl = "https://archive.org/download/".toHttpUrl().newBuilder()
                .addPathSegment(identifier)
                .addPathSegment(candidate.name)
                .build()
                .toString()
            val trackId = stableId("ia", "$identifier/${candidate.name}")
            val artistRef = ArtistRef(stableId("ar", fileArtist.lowercase()), fileArtist)
            val attribution = buildString {
                append(fileArtist.ifBlank { "Unknown artist" })
                append(" — \"").append(title).append("\"")
                if (year != null) append(" (").append(year).append(")")
                append(". ")
                if (licenseLabel.isNotBlank()) append("License: ").append(licenseLabel).append(". ")
                append("Source: ").append(pageUrl)
            }
            Track(
                id = trackId,
                title = title,
                artists = listOf(artistRef),
                albumId = "ia-album-$identifier",
                albumTitle = itemTitle,
                durationMs = durationMs,
                trackNumber = fileTrack,
                discNumber = 1,
                explicit = false,
                coverUrl = cover,
                audioPath = null,
                source = SourceKind.ARCHIVE,
                sourceUrl = pageUrl,
                license = licenseLabel,
                attribution = attribution,
                downloadUrl = downloadUrl,
                addedAt = 0L,
                year = year,
                genre = null,
            )
        }

        val description = cleanDescription(metadata.text("description"))
        val item = ArchiveItem(
            identifier = identifier,
            title = itemTitle,
            creator = creator,
            description = description,
            year = year,
            licenseUrl = licenseUrl,
            licenseLabel = licenseLabel,
            coverUrl = cover,
            pageUrl = pageUrl,
            tracks = tracks,
            truncated = truncated,
        )
        itemCache[identifier] = item
        item
    }

    private fun getJson(url: String, what: String): JsonObject {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw ArchiveException("Internet Archive $what failed (${response.code}). Check your connection and try again.")
                }
                val body = response.body?.string() ?: throw ArchiveException("Internet Archive returned an empty response.")
                return runCatching { json.parseToJsonElement(body).jsonObject }
                    .getOrElse { throw ArchiveException("Internet Archive returned an unexpected response.") }
            }
        } catch (error: ArchiveException) {
            throw error
        } catch (error: IOException) {
            throw ArchiveException("Couldn't reach the Internet Archive. Check your connection and try again.", error)
        }
    }

    companion object {
        const val USER_AGENT = "Muify/0.1 (Android; local music player)"
        private const val MIN_TRACK_BYTES = 200_000L
        private const val MAX_TRACKS = 80

        fun coverUrl(identifier: String): String = "https://archive.org/services/img/$identifier"

        /** Client-side guard: items must carry an explicit CC/PD licence; permissive mode excludes NC/ND. */
        fun isAllowedLicense(url: String?, permissiveOnly: Boolean): Boolean {
            if (url.isNullOrBlank()) return false
            val lower = url.lowercase()
            val known = lower.contains("creativecommons.org") || lower.contains("publicdomain")
            if (!known) return false
            if (!permissiveOnly) return true
            val restricted = Regex("/(nc|nd)(-|/|$)|by-nc|by-nd").containsMatchIn(lower)
            return !restricted
        }

        private fun cleanQuery(raw: String): String {
            val stripped = raw.trim().replace(Regex("[+\\-&|!(){}\\[\\]^\"~*?:\\\\/]"), " ")
                .replace(Regex("\\s+"), " ")
            return stripped.take(80)
        }

        private fun JsonObject.text(key: String): String? {
            val element = this[key] ?: return null
            return when (element) {
                is JsonPrimitive -> when {
                    element.isString -> element.content
                    else -> element.content
                }
                is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.content }.filter { it.isNotBlank() }.joinToString(", ").takeIf { it.isNotBlank() }
                else -> null
            }
        }

        private fun parseYear(value: String?): Int? {
            if (value.isNullOrBlank()) return null
            return Regex("(\\d{4})").find(value)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }

        private fun parseTrackNumber(value: String?): Int? {
            if (value.isNullOrBlank()) return null
            return Regex("^\\s*(\\d+)").find(value)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }

        fun parseLengthMs(value: String?): Long {
            if (value.isNullOrBlank()) return 0L
            val trimmed = value.trim()
            return if (trimmed.contains(':')) {
                val parts = trimmed.split(':').mapNotNull { it.toDoubleOrNull() }
                when (parts.size) {
                    2 -> ((parts[0] * 60) + parts[1]).toLong() * 1000
                    3 -> ((parts[0] * 3600) + (parts[1] * 60) + parts[2]).toLong() * 1000
                    else -> 0L
                }
            } else {
                ((trimmed.toDoubleOrNull() ?: 0.0) * 1000).toLong()
            }
        }

        fun cleanText(raw: String): String {
            var text = raw.replace(Regex("<[^>]*>"), " ")
            text = text
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return text
        }

        private fun cleanDescription(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            val text = cleanText(raw)
            return if (text.length > 320) text.take(317).trimEnd() + "…" else text
        }

        private fun titleFromFileName(fileName: String, creator: String): String {
            var base = fileName.substringBeforeLast('.').replace('_', ' ').replace(Regex("\\s+"), " ").trim()
            base = base.replace(Regex("^\\d{1,3}\\s*[-.\\s]\\s*"), "")
            if (creator.isNotBlank() && base.startsWith(creator, ignoreCase = true)) {
                base = base.removePrefix(creator).trimStart(' ', '-', '–', '—')
            }
            return base.ifBlank { "Untitled Track" }
        }

        fun licenseLabel(url: String?): String {
            if (url.isNullOrBlank()) return "Licence not specified"
            val lower = url.lowercase()
            return when {
                lower.contains("publicdomain/zero") -> "CC0 1.0 (public domain)"
                lower.contains("publicdomain/mark") -> "Public Domain Mark"
                lower.contains("publicdomain") -> "Public Domain"
                lower.contains("licenses/by-nc-nd/4.0") -> "CC BY-NC-ND 4.0"
                lower.contains("licenses/by-nc-nd/3.0") -> "CC BY-NC-ND 3.0"
                lower.contains("licenses/by-nc-sa/4.0") -> "CC BY-NC-SA 4.0"
                lower.contains("licenses/by-nc-sa/3.0") -> "CC BY-NC-SA 3.0"
                lower.contains("licenses/by-nc/4.0") -> "CC BY-NC 4.0"
                lower.contains("licenses/by-nc/3.0") -> "CC BY-NC 3.0"
                lower.contains("licenses/by-nd/4.0") -> "CC BY-ND 4.0"
                lower.contains("licenses/by-nd/3.0") -> "CC BY-ND 3.0"
                lower.contains("licenses/by-sa/4.0") -> "CC BY-SA 4.0"
                lower.contains("licenses/by-sa/3.0") -> "CC BY-SA 3.0"
                lower.contains("licenses/by/4.0") -> "CC BY 4.0"
                lower.contains("licenses/by/3.0/us") -> "CC BY 3.0 US"
                lower.contains("licenses/by/3.0") -> "CC BY 3.0"
                lower.contains("licenses/by/2.5") -> "CC BY 2.5"
                lower.contains("creativecommons.org") -> {
                    val match = Regex("/licenses/([a-z-]+)/(\\d\\.\\d)(?:/([a-z]{2}))?").find(lower)
                    if (match != null) {
                        val code = match.groupValues[1].uppercase()
                        val version = match.groupValues[2]
                        val jurisdiction = match.groupValues[3].uppercase()
                        buildString {
                            append("CC ").append(code).append(" ").append(version)
                            if (jurisdiction.isNotBlank()) append(" ").append(jurisdiction)
                        }
                    } else {
                        "See source page"
                    }
                }
                else -> "See source page"
            }
        }
    }
}
