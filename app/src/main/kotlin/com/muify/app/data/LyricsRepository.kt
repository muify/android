package com.muify.app.data

import com.muify.app.model.Track
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Collections

data class LyricLine(val timeMs: Long, val text: String)

data class LyricsResult(
    val synced: List<LyricLine> = emptyList(),
    val plain: String = "",
    val instrumental: Boolean = false,
) {
    val hasContent: Boolean get() = instrumental || synced.isNotEmpty() || plain.isNotBlank()
}

/**
 * Keyless lyrics lookup via lrclib.net. Only the track title/artist/album/duration are sent.
 * Results are cached in memory and failures degrade silently to "lyrics unavailable".
 */
class LyricsRepository(
    private val client: OkHttpClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val cache: MutableMap<String, LyricsResult?> = Collections.synchronizedMap(
        object : LinkedHashMap<String, LyricsResult?>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsResult?>?): Boolean = size > 32
        },
    )

    suspend fun fetch(track: Track): LyricsResult? = withContext(io) {
        val key = "${track.title.lowercase()}|${track.artistLine.lowercase()}|${track.durationMs / 1000}"
        if (cache.containsKey(key)) return@withContext cache[key]
        val result = runCatching { request(track) }.getOrNull()
        cache[key] = result
        result
    }

    private fun request(track: Track): LyricsResult? {
        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", track.title)
            .addQueryParameter("artist_name", track.artists.firstOrNull()?.name ?: track.artistLine)
            .apply {
                if (track.albumTitle.isNotBlank()) addQueryParameter("album_name", track.albumTitle)
                if (track.durationMs > 0) addQueryParameter("duration", (track.durationMs / 1000).toString())
            }
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Muify/0.1 (Android; local music player)")
            .header("Accept", "application/json")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            val array = runCatching { json.parseToJsonElement(body) as? JsonArray }.getOrNull() ?: return null
            val targetSeconds = track.durationMs / 1000.0
            val candidates = array.mapNotNull { it as? JsonObject }
            val best = candidates
                .filter { obj ->
                    val duration = (obj["duration"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
                    targetSeconds <= 0 || duration <= 0 || kotlin.math.abs(duration - targetSeconds) <= 12.0
                }
                .sortedWith(compareByDescending<JsonObject> { it.string("syncedLyrics") != null }.thenByDescending { it.bool("instrumental") == true })
                .firstOrNull()
                ?: candidates.firstOrNull()
                ?: return null
            val syncedText = best.string("syncedLyrics")
            val plainText = best.string("plainLyrics").orEmpty()
            val instrumental = best.bool("instrumental") == true
            val synced = syncedText?.let(::parseLrc).orEmpty()
            val result = LyricsResult(synced = synced, plain = plainText, instrumental = instrumental)
            return result.takeIf { it.hasContent }
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    companion object {
        private val TIME_TAG = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?]")
        private val META_TAG = Regex("^\\[[a-zA-Z]+:.*]$")

        /** Parses LRC text into sorted timed lines. Supports multiple timestamps per line. */
        fun parseLrc(lrc: String): List<LyricLine> {
            val lines = ArrayList<LyricLine>()
            for (raw in lrc.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty() || META_TAG.matches(line)) continue
                val matches = TIME_TAG.findAll(line).toList()
                if (matches.isEmpty()) continue
                val text = TIME_TAG.replace(line, "").trim()
                for (match in matches) {
                    val minutes = match.groupValues[1].toLongOrNull() ?: continue
                    val seconds = match.groupValues[2].toLongOrNull() ?: continue
                    val fractionRaw = match.groupValues[3]
                    val millis = when (fractionRaw.length) {
                        0 -> 0L
                        1 -> (fractionRaw.toLongOrNull() ?: 0L) * 100
                        2 -> (fractionRaw.toLongOrNull() ?: 0L) * 10
                        else -> fractionRaw.take(3).toLongOrNull() ?: 0L
                    }
                    lines.add(LyricLine((minutes * 60 + seconds) * 1000 + millis, text))
                }
            }
            lines.sortBy { it.timeMs }
            // Drop empty enhanced-LRC filler lines (e.g. "<00:01.00> ") but keep blank interlude lines.
            return lines.distinctBy { it.timeMs to it.text }
        }
    }
}
