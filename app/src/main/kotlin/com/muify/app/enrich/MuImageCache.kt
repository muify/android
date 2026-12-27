package com.muify.app.enrich

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/**
 * Downloads public artwork (album covers, artist images) into app-private storage so enriched
 * profiles remain available offline. Bounded by size and validated by magic bytes; never used for
 * audio.
 */
class MuImageCache(
    private val context: Context,
    private val client: OkHttpClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun cache(url: String, destRel: String): String? = withContext(io) {
        val cleanRel = destRel.trim().removePrefix("/")
        if (!cleanRel.startsWith("covers/") || cleanRel.contains("..")) return@withContext null
        if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return@withContext null
        val dest = File(context.filesDir, cleanRel)
        if (dest.exists() && dest.length() > 512L) return@withContext cleanRel
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "image/*")
                .build()
            client.newCall(request).execute().use responseUse@{ response ->
                if (!response.isSuccessful) return@responseUse null
                val body = response.body ?: return@responseUse null
                val contentType = response.header("Content-Type").orEmpty().lowercase()
                if (contentType.startsWith("text/") || contentType.contains("json") || contentType.contains("html")) return@responseUse null
                if (body.contentLength() > MAX_IMAGE_BYTES) return@responseUse null
                val tmpDir = File(context.filesDir, "tmp").apply { mkdirs() }
                val tmp = File(tmpDir, "img-${cleanRel.hashCode().toUInt().toString(16)}-${System.nanoTime()}.part")
                var total = 0L
                var tooLarge = false
                try {
                    body.byteStream().use { input ->
                        tmp.outputStream().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                total += read
                                if (total > MAX_IMAGE_BYTES) {
                                    tooLarge = true
                                    break
                                }
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    if (tooLarge || total < 300L || !looksLikeImage(tmp)) return@responseUse null
                    dest.parentFile?.mkdirs()
                    if (dest.exists()) dest.delete()
                    if (!tmp.renameTo(dest)) {
                        tmp.copyTo(dest, overwrite = true)
                    }
                    cleanRel
                } finally {
                    if (tmp.exists()) tmp.delete()
                }
            }
        }.onFailure { error -> Log.w(TAG, "Artwork cache failed for $url", error) }.getOrNull()
    }

    private fun looksLikeImage(file: File): Boolean {
        val header = ByteArray(12)
        val read = runCatching { file.inputStream().use { it.read(header) } }.getOrDefault(0)
        if (read < 4) return false
        val jpeg = header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
        val png = header[0] == 0x89.toByte() && header[1] == 0x50.toByte() && header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        val gif = header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte()
        val webp = read >= 12 && String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(header, 8, 4, Charsets.US_ASCII) == "WEBP"
        return jpeg || png || gif || webp
    }

    companion object {
        private const val TAG = "MuImageCache"
        const val USER_AGENT = "Muify/0.2 (Android; local music library)"
        private const val MAX_IMAGE_BYTES = 8L * 1024 * 1024
    }
}
