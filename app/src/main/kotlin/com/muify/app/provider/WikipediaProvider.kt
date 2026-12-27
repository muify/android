package com.muify.app.provider

import com.muify.app.model.ArtistProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.Locale

/**
 * English Wikipedia artist biography + lead image provider.
 *
 * Resolution order (verified Dec 2026):
 * 1. REST summary for `"<name> (band)"` (e.g. `/api/rest_v1/page/summary/Adele`).
 * 2. Search fallback `action=query&list=search&srsearch=<name> band` → `query.search[].title`,
 *    keeping titles whose base name matches the artist (e.g. `Adele`, `Radiohead`).
 * 3. REST summary for the best candidate title.
 *
 * A page is accepted only when it looks like a musical artist: the title has an artist suffix
 * (`(band)`, `(musician)`, `(singer)`, …) or the description/extract mentions music keywords, and
 * it is not a disambiguation or a non-artist work page. Summary fields used:
 * `title`, `description`, `extract`, `type`, `thumbnail.source`, `originalimage.source`,
 * `content_urls.desktop.page`.
 *
 * Only artist enrichment is supported; track/album methods keep the interface defaults (null).
 * Requests are paced at >= 250 ms (Wikimedia etiquette) via [ProviderHttp].
 */
class WikipediaProvider(
    client: OkHttpClient,
    io: CoroutineDispatcher = Dispatchers.IO,
) : MetadataProvider {
    override val descriptor: ProviderDescriptor = ProviderCatalog.WIKIPEDIA

    private val http = ProviderHttp(client, io, minIntervalMs = MIN_INTERVAL_MS)

    override suspend fun enrichArtist(query: ArtistQuery): ArtistProfile? = safeProviderCall {
        enrichArtistInternal(query)
    }

    override suspend fun healthCheck(): ProviderHealth {
        val started = System.nanoTime()
        return try {
            val summary = fetchSummary(HEALTH_PAGE_TITLE)
            val latency = (System.nanoTime() - started) / 1_000_000L
            if (summary != null && summary.str("extract") != null) {
                ProviderHealth(true, "Wikipedia summary responded for ${summary.str("title") ?: HEALTH_PAGE_TITLE}.", latency)
            } else {
                ProviderHealth(false, "Wikipedia summary unavailable (offline or rate-limited).", latency)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            ProviderHealth(false, e.message ?: "Wikipedia health check failed.", (System.nanoTime() - started) / 1_000_000L)
        }
    }

    private suspend fun enrichArtistInternal(query: ArtistQuery): ArtistProfile? {
        val name = query.name.trim()
        if (name.isEmpty()) return null

        // 1) Direct disambiguated band page.
        val directTitle = "$name (band)"
        val direct = fetchSummary(directTitle)
        if (direct != null && isArtistSummary(direct)) {
            return buildProfile(query, direct)
        }

        // 2) Search fallback, then 3) summary for the best matching title(s).
        val searchJson = http.getJson(searchUrl(name))?.asObj() ?: return null
        val titles = searchJson.obj("query")?.objects("search").orEmpty().mapNotNull { it.str("title") }
        val ranked = titles
            .mapIndexedNotNull { index, title -> rankSearchTitle(title, name)?.let { candidate -> candidate to index } }
            .sortedWith(compareByDescending<Pair<SearchCandidate, Int>> { it.first.score }.thenBy { it.second })
            .map { it.first.title }
            .distinct()
            .take(MAX_SUMMARY_FALLBACKS)
        for (title in ranked) {
            if (title.equals(directTitle, ignoreCase = true)) continue
            val summary = fetchSummary(title) ?: continue
            if (isArtistSummary(summary)) return buildProfile(query, summary)
        }
        return null
    }

    private suspend fun fetchSummary(pageTitle: String): JsonObject? {
        val url = SUMMARY_ENDPOINT.toHttpUrl().newBuilder()
            .addPathSegment(pageTitle.replace(' ', '_'))
            .build()
            .toString()
        val json = http.getJson(url)?.asObj() ?: return null
        if (json.str("extract") == null) return null
        return json
    }

    private fun searchUrl(name: String): String = SEARCH_ENDPOINT.toHttpUrl().newBuilder()
        .addQueryParameter("action", "query")
        .addQueryParameter("list", "search")
        .addQueryParameter("srsearch", "$name band")
        .addQueryParameter("format", "json")
        .addQueryParameter("srlimit", "5")
        .build()
        .toString()

    /** Accepts search hits whose base title matches the artist name and whose suffix is artist-like. */
    private fun rankSearchTitle(title: String, artistName: String): SearchCandidate? {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return null
        val match = TITLE_SUFFIX_REGEX.find(trimmed)
        val base = (match?.groupValues?.getOrNull(1) ?: trimmed).trim()
        val suffix = match?.groupValues?.getOrNull(2)?.trim()?.lowercase(Locale.ROOT)
        if (base.isEmpty()) return null
        if (!TextMatch.sameName(base, artistName)) return null
        if (suffix != null && suffix in NON_ARTIST_SUFFIXES) return null
        val score = when {
            suffix == null && TextMatch.normalize(trimmed) == TextMatch.normalize(artistName) -> 1.0
            suffix == "band" -> 0.95
            suffix != null && suffix in ARTIST_SUFFIXES -> 0.9
            suffix != null -> 0.6
            else -> 0.8
        }
        return SearchCandidate(trimmed, score)
    }

    private fun isArtistSummary(summary: JsonObject): Boolean {
        val type = summary.str("type")?.lowercase(Locale.ROOT)
        if (type == "disambiguation" || type == "no-extract" || type == "mainpage" || type?.contains("disambig") == true) {
            return false
        }
        val extract = cleanText(summary.str("extract")) ?: return false
        val title = summary.str("title").orEmpty()
        val description = summary.str("description").orEmpty()
        val suffix = TITLE_SUFFIX_REGEX.find(title)?.groupValues?.getOrNull(2)?.trim()?.lowercase(Locale.ROOT)
        if (suffix != null && suffix in NON_ARTIST_SUFFIXES) return false
        if (suffix != null && suffix in ARTIST_SUFFIXES) return true
        return ARTIST_KEYWORD.containsMatchIn("$description $extract")
    }

    private fun buildProfile(query: ArtistQuery, summary: JsonObject): ArtistProfile? {
        val bio = cleanText(summary.str("extract")) ?: return null
        val original = summary.obj("originalimage")?.str("source")
        val thumbnail = summary.obj("thumbnail")?.str("source")
        val imageUrl = listOf(original, thumbnail).firstOrNull { it != null && it.startsWith("https://") }
        val pageUrl = summary.obj("content_urls")?.obj("desktop")?.str("page")
            ?: summary.obj("content_urls")?.obj("mobile")?.str("page")
            ?: wikiPageUrl(summary.str("title") ?: query.name)
        return ArtistProfile(
            artistId = query.artistId,
            name = query.name,
            bio = capText(bio, MAX_BIO_CHARS),
            shortBio = buildShortBio(bio),
            imageUrl = imageUrl,
            sourceUrls = mapOf("wikipedia" to pageUrl),
            sources = listOf("wikipedia"),
            confidence = 0.75f,
        )
    }

    private fun buildShortBio(bio: String): String {
        val sentences = SENTENCE_SPLIT.split(bio).map { it.trim() }.filter { it.isNotEmpty() }
        if (sentences.isEmpty()) return capText(bio, MAX_SHORT_BIO_CHARS)
        val builder = StringBuilder()
        for (sentence in sentences) {
            val candidate = if (builder.isEmpty()) sentence else "$builder $sentence"
            if (candidate.length <= MAX_SHORT_BIO_CHARS) {
                builder.setLength(0)
                builder.append(candidate)
            } else if (builder.isEmpty()) {
                return capText(sentence, MAX_SHORT_BIO_CHARS)
            } else {
                break
            }
        }
        return builder.toString().ifEmpty { capText(bio, MAX_SHORT_BIO_CHARS) }
    }

    private fun wikiPageUrl(title: String): String {
        val slug = title.trim().replace(' ', '_')
        return "https://en.wikipedia.org/wiki/$slug"
    }

    /** Decodes the handful of HTML entities Wikipedia emits, strips any tags, collapses spaces. */
    private fun cleanText(raw: String?): String? {
        val source = raw?.takeIf { it.isNotBlank() } ?: return null
        val withoutTags = TAG_REGEX.replace(source, " ")
        val decoded = decodeEntities(withoutTags)
        val cleaned = TAG_REGEX.replace(decoded, " ")
        val collapsed = WHITESPACE.replace(cleaned, " ").trim()
        return collapsed.takeIf { it.isNotEmpty() }
    }

    private fun decodeEntities(text: String): String {
        var out = text
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&ndash;", "–")
            .replace("&mdash;", "—")
            .replace("&hellip;", "…")
        out = NUMERIC_ENTITY.replace(out) { match ->
            val code = match.groupValues[1].toIntOrNull()
            if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else match.value
        }
        out = HEX_ENTITY.replace(out) { match ->
            val code = match.groupValues[1].toIntOrNull(16)
            if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else match.value
        }
        return out
    }

    private data class SearchCandidate(val title: String, val score: Double)

    private companion object {
        const val SUMMARY_ENDPOINT = "https://en.wikipedia.org/api/rest_v1/page/summary/"
        const val SEARCH_ENDPOINT = "https://en.wikipedia.org/w/api.php"
        const val HEALTH_PAGE_TITLE = "Adele"
        const val MIN_INTERVAL_MS = 250L
        const val MAX_SUMMARY_FALLBACKS = 3
        const val MAX_BIO_CHARS = 2000
        const val MAX_SHORT_BIO_CHARS = 280

        val TITLE_SUFFIX_REGEX = Regex("^(.*?)\\s*\\(([^)]+)\\)\\s*$")
        val TAG_REGEX = Regex("<[^>]+>")
        val WHITESPACE = Regex("\\s+")
        val SENTENCE_SPLIT = Regex("(?<=[.!?])\\s+")
        val NUMERIC_ENTITY = Regex("&#(\\d{1,7});")
        val HEX_ENTITY = Regex("&#[xX]([0-9a-fA-F]{1,6});")

        val ARTIST_KEYWORD = Regex(
            "(?i)\\b(band|rock|musician|singer|rapper|group|duo|composer|dj|producer|musical)\\b",
        )

        /** Disambiguators that clearly denote a musical artist. */
        val ARTIST_SUFFIXES = setOf(
            "band", "rock band", "musical group", "group", "duo", "musician", "singer",
            "singer-songwriter", "rapper", "composer", "dj", "d.j.", "record producer", "producer",
            "songwriter", "guitarist", "vocalist", "drummer", "bassist", "keyboardist", "orchestra",
            "musical artist",
        )

        /** Disambiguators that denote a work/other topic rather than an artist. */
        val NON_ARTIST_SUFFIXES = setOf(
            "album", "studio album", "live album", "compilation album", "soundtrack", "soundtrack album",
            "song", "single", "ep", "extended play", "film", "book", "novel", "musical", "opera",
            "disambiguation", "record label", "discography", "band discography", "company", "magazine",
            "tv series", "television series", "video game",
        )
    }
}
