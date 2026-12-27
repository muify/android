package com.muify.app.provider

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.text.Normalizer
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/** Shared descriptive User-Agent for every public metadata API Muify talks to. */
internal const val MUIFY_PROVIDER_USER_AGENT = "Muify/0.2 ( local music library enrichment )"

/** Lenient JSON used for all JSON-element parsing in metadata providers. */
internal val ProviderJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

/**
 * Polite HTTP helper shared by the metadata providers.
 *
 * - Serialises request *starts* on a per-instance pacing clock (mutex-guarded slot reservation), so
 *   no mutex is held while sleeping or waiting on the network and cancellations cannot deadlock.
 * - Retries HTTP 429/502/503/504 and IO failures up to [maxAttempts], honouring `Retry-After`
 *   (capped at 10 s) or falling back to 1 s / 2 s / 4 s exponential backoff.
 * - Returns null for 404, other 4xx/5xx or exhausted retries; never throws except cancellation.
 * - Caches successful JSON GETs in memory keyed by URL for the session, with a bounded entry count.
 * - Runs blocking OkHttp calls on the injected IO dispatcher with a conservative call timeout
 *   (never tighter than a caller-supplied shorter timeout).
 */
internal class ProviderHttp(
    client: OkHttpClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val minIntervalMs: Long = 1000L,
    private val userAgent: String = MUIFY_PROVIDER_USER_AGENT,
    private val maxAttempts: Int = 3,
    private val maxCacheEntries: Int = 256,
) {
    private val callClient: OkHttpClient = client.newBuilder().apply {
        // Reuse the injected client, but cap overly generous defaults so one stalled host cannot
        // block an enrichment run for minutes. Shorter custom timeouts (tests, callers) are kept.
        if (client.callTimeoutMillis == 0) callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (client.connectTimeoutMillis == 0 || client.connectTimeoutMillis > CONNECT_TIMEOUT_SECONDS * 1000) {
            connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
        if (client.readTimeoutMillis == 0 || client.readTimeoutMillis > READ_TIMEOUT_SECONDS * 1000) {
            readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
    }.build()

    private val json = ProviderJson
    private val paceMutex = Mutex()
    private var nextSlotNanos: Long = 0L
    private val jsonCache = ConcurrentHashMap<String, JsonElement>()

    /**
     * GET a URL and parse it as JSON. Returns null on any failure. Successful parses are cached by
     * URL for the lifetime of the provider (bounded cache, arbitrary eviction when full).
     */
    suspend fun getJson(url: String, headers: Map<String, String> = emptyMap()): JsonElement? {
        if (url.isBlank()) return null
        jsonCache[url]?.let { return it }
        return try {
            val text = getText(url, headers) ?: return null
            val parsed = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return null
            cachePut(url, parsed)
            parsed
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /** GET a URL as raw text with pacing and retries. Returns null on failure. */
    suspend fun getText(url: String, headers: Map<String, String> = emptyMap()): String? {
        if (url.isBlank()) return null
        var attempt = 0
        while (attempt < maxAttempts) {
            attempt++
            val request = try {
                Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Accept", "application/json")
                    .apply { headers.forEach { (name, value) -> header(name, value) } }
                    .build()
            } catch (_: IllegalArgumentException) {
                return null
            }
            pace()
            val raw = executeOnce(request)
            when {
                raw.code in 200..299 -> return raw.body?.takeIf { it.isNotBlank() }
                raw.code == 404 || raw.code in 400..499 && raw.code != 429 -> return null
                raw.code == 429 || raw.code == 502 || raw.code == 503 || raw.code == 504 || raw.code == CODE_IO_ERROR -> {
                    if (attempt >= maxAttempts) return null
                    val waitMs = raw.retryAfterMs?.coerceIn(0L, MAX_RETRY_AFTER_MS) ?: backoffMs(attempt)
                    delay(waitMs)
                }
                else -> return null
            }
        }
        return null
    }

    /** Reserve the next request start slot at least [minIntervalMs] after the previous one. */
    private suspend fun pace() {
        val intervalNanos = minIntervalMs.coerceAtLeast(0L) * 1_000_000L
        val waitMs = paceMutex.withLock {
            val now = System.nanoTime()
            val slot = if (now > nextSlotNanos) now else nextSlotNanos
            nextSlotNanos = slot + intervalNanos
            ((slot - now) + 999_999L) / 1_000_000L
        }
        if (waitMs > 0L) delay(waitMs)
    }

    private suspend fun executeOnce(request: Request): RawResponse {
        try {
            val response = withContext(io) {
                val call = callClient.newCall(request)
                val finished = AtomicBoolean(false)
                // A lightweight child cancels the in-flight OkHttp call as soon as this coroutine
                // is cancelled, without holding any mutex or blocking another dispatcher thread.
                val cancelWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        if (!finished.get()) runCatching { call.cancel() }
                    }
                }
                try {
                    call.execute().use { resp ->
                        val retryAfter = parseRetryAfterMillis(resp.header("Retry-After"))
                        val body = try {
                            resp.body?.string()
                        } catch (_: IOException) {
                            null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            null
                        }
                        RawResponse(resp.code, body, retryAfter)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    RawResponse(CODE_IO_ERROR, null, null)
                } catch (_: Throwable) {
                    RawResponse(CODE_LOCAL_ERROR, null, null)
                } finally {
                    finished.set(true)
                    cancelWatcher.cancel()
                }
            }
            // If the job was cancelled while the blocking call unwound, surface cancellation.
            coroutineContext.ensureActive()
            return response
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return RawResponse(CODE_LOCAL_ERROR, null, null)
        }
    }

    private fun cachePut(url: String, value: JsonElement) {
        if (maxCacheEntries <= 0) return
        synchronized(jsonCache) {
            if (jsonCache.size >= maxCacheEntries) {
                val evict = (maxCacheEntries / 4).coerceAtLeast(1)
                val iterator = jsonCache.keys.iterator()
                var removed = 0
                while (removed < evict && iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                    removed++
                }
            }
            jsonCache[url] = value
        }
    }

    private fun backoffMs(attempt: Int): Long {
        val step = (attempt - 1).coerceIn(0, 3)
        return 1000L * (1L shl step) // 1 s, 2 s, 4 s, 8 s
    }

    private fun parseRetryAfterMillis(header: String?): Long? {
        val value = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        value.toLongOrNull()?.let { seconds ->
            return (seconds.coerceAtLeast(0L) * 1000L).coerceAtMost(MAX_RETRY_AFTER_MS)
        }
        return try {
            val target = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            (target - System.currentTimeMillis()).coerceIn(0L, MAX_RETRY_AFTER_MS)
        } catch (_: Exception) {
            null
        }
    }

    private data class RawResponse(
        val code: Int,
        val body: String?,
        val retryAfterMs: Long?,
    )

    private companion object {
        const val CODE_IO_ERROR = -1
        const val CODE_LOCAL_ERROR = -2
        const val MAX_RETRY_AFTER_MS = 10_000L
        const val CALL_TIMEOUT_SECONDS = 15L
        const val CONNECT_TIMEOUT_SECONDS = 10L
        const val READ_TIMEOUT_SECONDS = 20L
    }
}

/** Runs a provider enrichment block, swallowing any failure (except cancellation) as null. */
internal suspend fun <T> safeProviderCall(block: suspend () -> T?): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Throwable) {
    null
}

// ------------------------------------------------------------------------------------------------
// Tolerant JSON helpers (missing or wrong-typed fields simply yield null/empty)
// ------------------------------------------------------------------------------------------------

internal fun JsonElement?.asObj(): JsonObject? = this as? JsonObject
internal fun JsonElement?.asArr(): JsonArray? = this as? JsonArray

internal fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject
internal fun JsonObject?.arr(key: String): JsonArray? = this?.get(key) as? JsonArray

/** Trimmed, non-blank primitive content (strings, numbers and booleans are all tolerated). */
internal fun JsonObject?.str(key: String): String? =
    (this?.get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

internal fun JsonObject?.rawStr(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull

internal fun JsonObject?.int(key: String): Int? {
    val raw = rawStr(key)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return raw.toIntOrNull() ?: raw.toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt()
}

internal fun JsonObject?.long(key: String): Long? {
    val raw = rawStr(key)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return raw.toLongOrNull() ?: raw.toDoubleOrNull()?.takeIf { it.isFinite() }?.toLong()
}

internal fun JsonObject?.double(key: String): Double? =
    rawStr(key)?.trim()?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.takeIf { it.isFinite() }

internal fun JsonObject?.bool(key: String): Boolean? {
    val primitive = this?.get(key) as? JsonPrimitive ?: return null
    primitive.booleanOrNull?.let { return it }
    return when (primitive.contentOrNull?.trim()?.lowercase(Locale.ROOT)) {
        "true", "1", "yes" -> true
        "false", "0", "no" -> false
        else -> null
    }
}

internal fun JsonArray?.objects(): List<JsonObject> = this?.mapNotNull { it as? JsonObject }.orEmpty()

internal fun JsonObject?.objects(key: String): List<JsonObject> = this?.arr(key)?.objects().orEmpty()

internal fun JsonObject?.firstObject(key: String): JsonObject? = this?.objects(key)?.firstOrNull()

/** Reads either a JSON array of strings or a single string as a list of non-blank values. */
internal fun JsonObject?.strings(key: String): List<String> {
    val element = this?.get(key) ?: return emptyList()
    return when (element) {
        is JsonArray -> element.mapNotNull { item ->
            (item as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        }
        is JsonPrimitive -> listOfNotNull(element.contentOrNull?.trim()?.takeIf { it.isNotEmpty() })
        else -> emptyList()
    }
}

/** MusicBrainz-style `[{"name": ...}, ...]` lists. */
internal fun JsonObject?.namedList(key: String): List<String> =
    this?.objects(key).orEmpty().mapNotNull { it.str("name") }

// ------------------------------------------------------------------------------------------------
// Shared value normalisation helpers
// ------------------------------------------------------------------------------------------------

/** Deduplicates names case-insensitively while preserving first-seen spelling and order. */
internal fun dedupeNames(values: Iterable<String?>, limit: Int = 32): List<String> {
    val seen = HashSet<String>()
    val out = ArrayList<String>()
    for (value in values) {
        val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: continue
        if (seen.add(text.lowercase(Locale.ROOT))) {
            out += text
            if (out.size >= limit) break
        }
    }
    return out
}

/** Extracts a plausible four-digit year from an ISO-ish date string. */
internal fun parseYear(raw: String?): Int? {
    val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val match = Regex("\\b(\\d{4})\\b").find(text) ?: return null
    return match.groupValues.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1000..2999 }
}

/** Normalises ISO timestamps like `2012-04-15T12:00:00Z` to `2012-04-15`, keeping partial dates. */
internal fun normalizeIsoDate(raw: String?): String? {
    val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when {
        Regex("^\\d{4}-\\d{2}-\\d{2}").containsMatchIn(text) -> text.take(10)
        Regex("^\\d{4}-\\d{2}$").matches(text) || Regex("^\\d{4}$").matches(text) -> text
        else -> text
    }
}

/**
 * Maps release-group primary/secondary types (or similar provider type labels) onto the small
 * album-type vocabulary used by the UI. Returns null when no type information exists.
 */
internal fun classifyAlbumType(primary: String?, secondaryTypes: List<String>): String? {
    val secondary = secondaryTypes.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
    val primaryType = primary?.trim()?.lowercase(Locale.ROOT).orEmpty()
    return when {
        "live" in secondary -> "Live"
        "compilation" in secondary -> "Compilation"
        primaryType == "single" -> "Single"
        primaryType == "ep" -> "EP"
        primaryType == "album" -> "Album"
        primaryType.contains("compilation") -> "Compilation"
        primaryType.contains("live") -> "Live"
        primaryType.contains("single") -> "Single"
        primaryType == "ep" || primaryType.contains("extended") -> "EP"
        primaryType.contains("album") -> "Album"
        primaryType.isEmpty() -> null
        else -> "Other"
    }
}

/** Cover Art Archive front artwork URL for a MusicBrainz release group, if known. */
internal fun coverArtArchiveUrl(releaseGroupId: String?): String? {
    val id = releaseGroupId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return "https://coverartarchive.org/release-group/$id/front-500"
}

/** Caps text to [maxLength] characters, preferring a word boundary and adding an ellipsis. */
internal fun capText(text: String, maxLength: Int): String {
    if (text.length <= maxLength) return text
    val cut = text.substring(0, (maxLength - 1).coerceAtLeast(1))
    val lastSpace = cut.lastIndexOf(' ')
    val graceful = if (lastSpace >= maxLength / 2) cut.substring(0, lastSpace) else cut
    return graceful.trimEnd().trimEnd(',', ';', ':', '-', '–', '—') + "…"
}

// ------------------------------------------------------------------------------------------------
// Text matching shared by track / album / artist candidate pickers
// ------------------------------------------------------------------------------------------------

/**
 * Conservative fuzzy matching for library metadata. All methods are pure and deterministic.
 * Strong scores (>= 0.95) mean normalised exact equality; base-title equality scores 0.88.
 */
internal object TextMatch {
    private val accentMarks = Regex("\\p{M}+")
    private val apostrophes = Regex("['\u2019\u2018`]")
    private val nonAlnum = Regex("[^\\p{L}\\p{N}]+")
    private val whitespace = Regex("\\s+")
    private val bracketSegments = Regex("\\([^)]*\\)|\\[[^\\]]*\\]|\\{[^}]*\\}")
    private val dashSeparator = Regex("\\s+[-–—]\\s+")
    private val qualifierWords = Regex(
        "(?i)\\b(remaster(?:ed)?|deluxe|bonus|live|demo|acoustic|radio|edit|single|album|version|mono|stereo|instrumental|explicit|clean|extended|anniversary|edition|mix|original)\\b",
    )
    private val creditSeparator = Regex("(?i)\\s*(?:,|;|/|\\bfeat\\.?|\\bfeaturing\\b|\\bft\\.?|&|\\band\\b)\\s*")
    private val liveMarker = Regex(
        "(?i)(\\blive at\\b|\\blive from\\b|\\blive in\\b|\\blive on\\b|\\blive version\\b|\\bunplugged\\b|\\bin concert\\b|[\\[(]live[\\])]|\\blive\\b)",
    )
    private val coverMarker = Regex("(?i)\\bcover (?:version|of)\\b")

    fun normalize(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var text = Normalizer.normalize(raw, Normalizer.Form.NFKD)
        text = accentMarks.replace(text, "")
        text = apostrophes.replace(text, "")
        text = text.lowercase(Locale.ROOT)
        text = text.replace("&", " and ")
        text = text.replace(Regex("\\bpt\\b"), "part")
        text = text.replace(Regex("\\bvol\\b"), "volume")
        text = text.replace(Regex("\\bfeat\\b"), "featuring")
        text = text.replace(Regex("\\bft\\b"), "featuring")
        text = nonAlnum.replace(text, " ")
        return whitespace.replace(text, " ").trim()
    }

    /** Title with parenthetical/bracketed extras and " - Remastered …" qualifiers removed. */
    fun baseTitle(raw: String?): String {
        val text = raw ?: return ""
        val strippedBrackets = bracketSegments.replace(text, " ")
        var strippedDash = strippedBrackets
        val separators = dashSeparator.findAll(strippedBrackets).toList()
        for (match in separators.reversed()) {
            val suffix = strippedBrackets.substring(match.range.last + 1)
            if (qualifierWords.containsMatchIn(suffix)) {
                strippedDash = strippedBrackets.substring(0, match.range.first)
                break
            }
        }
        return normalize(strippedDash).ifEmpty { normalize(text) }
    }

    fun sameName(a: String?, b: String?): Boolean {
        val na = normalize(a)
        val nb = normalize(b)
        if (na.isEmpty() || nb.isEmpty()) return false
        if (na == nb) return true
        return na.removePrefix("the ") == nb.removePrefix("the ")
    }

    /**
     * 1.0 for normalised equality, 0.88 for base-title equality, then decreasing containment
     * scores; 0 when unrelated.
     */
    fun titleScore(query: String?, candidate: String?): Double {
        val q = normalize(query)
        val c = normalize(candidate)
        if (q.isEmpty() || c.isEmpty()) return 0.0
        if (q == c) return 1.0
        val qb = baseTitle(query)
        val cb = baseTitle(candidate)
        if (qb.isNotEmpty() && qb == cb) return 0.88
        if (qb.removePrefix("the ") == cb.removePrefix("the ") && qb.isNotEmpty()) return 0.86
        val qPhrase = " $q "
        val cPhrase = " $c "
        if (q.length >= 4 && cPhrase.contains(qPhrase)) {
            return 0.55 + 0.25 * (q.length.toDouble() / c.length)
        }
        if (c.length >= 4 && qPhrase.contains(" $c ")) {
            return 0.55 + 0.25 * (c.length.toDouble() / q.length)
        }
        val qbPhrase = " $qb "
        val cbPhrase = " $cb "
        if (qb.length >= 4 && cbPhrase.contains(qbPhrase)) {
            return 0.50 + 0.25 * (qb.length.toDouble() / cb.length.coerceAtLeast(1))
        }
        if (cb.length >= 4 && qbPhrase.contains(" $cb ")) {
            return 0.50 + 0.25 * (cb.length.toDouble() / qb.length.coerceAtLeast(1))
        }
        return 0.0
    }

    /**
     * Scores how well a candidate artist credit matches any query artist. Returns 0.5 when the
     * query has no artist (neutral), 1.0 on exact name equality after normalisation.
     */
    fun artistScore(queryArtists: List<String>, candidateArtists: List<String>): Double {
        val queries = queryArtists.mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() } }
        if (queries.isEmpty()) return 0.5
        val candidates = candidateArtists.flatMap { creditVariants(it) }.distinct()
        if (candidates.isEmpty()) return 0.0

        fun scoreOne(query: String, primary: Boolean): Double {
            val q = normalize(query).removePrefix("the ")
            if (q.isEmpty()) return 0.0
            var best = 0.0
            for (candidate in candidates) {
                val c = candidate.removePrefix("the ")
                val hit = when {
                    q == candidate || q == c -> 1.0
                    " $candidate ".contains(" $q ") || " $c ".contains(" $q ") -> 0.88
                    " $q ".contains(" $c ") || " $q ".contains(" $candidate ") -> 0.82
                    else -> 0.0
                }
                if (hit > best) best = hit
            }
            return if (primary) best else best * 0.85
        }

        var best = scoreOne(queries.first(), primary = true)
        for (index in 1 until queries.size) {
            best = maxOf(best, scoreOne(queries[index], primary = false))
        }
        return best
    }

    private fun creditVariants(raw: String): List<String> {
        val full = normalize(raw)
        if (full.isEmpty()) return emptyList()
        val parts = creditSeparator.split(raw).map { normalize(it) }.filter { it.isNotEmpty() }
        return (listOf(full) + parts).distinct()
    }

    /**
     * Down-weights karaoke / cover / live / tribute candidates unless the query itself asks for
     * that kind of version. Returns a multiplier in (0, 1]; 1.0 means no penalty.
     */
    fun versionPenalty(candidateTexts: List<String?>, queryText: String?): Double {
        val haystack = candidateTexts.filterNotNull().joinToString(" ").lowercase(Locale.ROOT)
        if (haystack.isBlank()) return 1.0
        val query = queryText.orEmpty().lowercase(Locale.ROOT)
        var penalty = 1.0
        val queryWantsKaraoke = containsWord(query, "karaoke") || query.contains("in the style of") || query.contains("made famous")
        if (!queryWantsKaraoke && (
                containsWord(haystack, "karaoke") ||
                    haystack.contains("made famous by") ||
                    haystack.contains("in the style of") ||
                    haystack.contains("originally performed") ||
                    containsWord(haystack, "tribute") ||
                    haystack.contains("backing track")
                )
        ) {
            penalty *= 0.25
        }
        if (!containsWord(query, "cover") && coverMarker.containsMatchIn(haystack)) {
            penalty *= 0.4
        }
        val queryWantsLive = containsWord(query, "live") || query.contains("unplugged") || query.contains("in concert")
        if (!queryWantsLive && liveMarker.containsMatchIn(haystack)) {
            penalty *= 0.3
        }
        return penalty
    }

    private fun containsWord(text: String, word: String): Boolean =
        Regex("(?<![\\p{L}\\p{N}])${Regex.escape(word)}(?![\\p{L}\\p{N}])").containsMatchIn(text)

    /** 1.0 within [toleranceMs], decaying to 0 at tolerance + 30 s; 0.5 when duration is unknown. */
    fun durationScore(queryMs: Long, candidateMs: Long, toleranceMs: Long = 12_000L): Double {
        if (queryMs <= 0L || candidateMs <= 0L) return 0.5
        val diff = abs(queryMs - candidateMs)
        if (diff <= toleranceMs) return 1.0
        if (diff >= toleranceMs + 30_000L) return 0.0
        return 1.0 - (diff - toleranceMs).toDouble() / 30_000.0
    }

    fun durationWithin(queryMs: Long, candidateMs: Long, toleranceMs: Long): Boolean =
        queryMs <= 0L || candidateMs <= 0L || abs(queryMs - candidateMs) <= toleranceMs

    /** Strips Lucene-hostile punctuation and collapses whitespace for a quoted phrase. */
    fun lucenePhrase(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val unsafe = "\"\\+-!(){}[]^~*?:/|<>"
        val cleaned = buildString {
            for (ch in raw) {
                when {
                    ch.isISOControl() -> append(' ')
                    ch in unsafe -> append(' ')
                    else -> append(ch)
                }
            }
        }
        // Expand common abbreviations so "Pt. 2" finds the canonical "Part 2" tokens.
        val expanded = cleaned
            .replace(Regex("(?i)\\bpt\\.?(?=\\s|$)"), "part")
            .replace(Regex("(?i)\\bvol\\.?(?=\\s|$)"), "volume")
            .replace(Regex("(?i)\\bfeat\\.?(?=\\s|$)"), "featuring")
            .replace(Regex("(?i)\\bft\\.?(?=\\s|$)"), "featuring")
        return whitespace.replace(expanded, " ").trim()
    }
}
