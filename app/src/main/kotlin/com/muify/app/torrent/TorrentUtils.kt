package com.muify.app.torrent

import java.net.URLDecoder

/** Pure helpers shared by the torrent engine, view model and unit tests. */
object TorrentUtils {
    val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "webm", "m4b")

    fun isAudioFile(path: String): Boolean {
        val name = path.substringAfterLast('/')
        if (name.startsWith("._") || name.startsWith(".")) return false
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in AUDIO_EXTENSIONS
    }

    /** Returns a lowercase 40-char v1 info hash, or null when the magnet URI is not supported. */
    fun extractMagnetInfoHash(magnet: String): String? {
        val trimmed = magnet.trim()
        if (!trimmed.startsWith("magnet:?", ignoreCase = true)) return null
        val match = Regex("""(?i)(?:^|[?&])xt=urn(?:%3A|:)btih(?:%3A|:)([A-Za-z0-9]+)""").find(trimmed) ?: return null
        val raw = match.groupValues[1]
        return when (raw.length) {
            40 -> raw.lowercase().takeIf { it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
            32 -> base32ToHex(raw)
            else -> null
        }
    }

    fun isValidMagnet(magnet: String): Boolean = extractMagnetInfoHash(magnet) != null

    fun magnetDisplayName(magnet: String): String {
        val encoded = Regex("""(?i)(?:^|[?&])dn=([^&]+)""").find(magnet)?.groupValues?.getOrNull(1)
        if (!encoded.isNullOrBlank()) {
            val decoded = runCatching { URLDecoder.decode(encoded.replace("+", "%2B"), "UTF-8") }.getOrNull()
            if (!decoded.isNullOrBlank()) return decoded.trim().take(120)
        }
        val hash = extractMagnetInfoHash(magnet)
        return hash?.take(12)?.let { "Torrent $it…" } ?: "Magnet download"
    }

    fun toFileEntries(files: List<Pair<String, Long>>): List<TorrentFileEntry> =
        files.mapIndexed { index, (path, size) ->
            TorrentFileEntry(index = index, path = path, sizeBytes = size.coerceAtLeast(0L), audio = isAudioFile(path))
        }

    /**
     * Audio files are selected by default; non-audio files are never downloaded or imported.
     * When a release offers the same track in several formats (common for Internet Archive
     * items: MP3 + OGG + FLAC), only the best format per file name is selected to avoid
     * importing duplicates. Users can still change the selection in the preview.
     */
    fun defaultSelection(files: List<TorrentFileEntry>): Set<Int> {
        val audio = files.filter { it.audio }
        val byStem = audio.groupBy { it.path.substringBeforeLast('.').lowercase() }
        return byStem.values.map { group ->
            group.maxByOrNull { formatRank(it.path) }!!.index
        }.toSet()
    }

    private fun formatRank(path: String): Int {
        val ext = path.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "flac" -> 100
            "wav" -> 95
            "m4a", "aac" -> 85
            "mp3" -> 80
            "opus" -> 70
            "ogg" -> 60
            "webm" -> 40
            else -> 10
        }
    }

    /**
     * Prefers the exact audio file named by a pinned match (for example the matched MP3 inside an
     * Internet Archive item torrent). Falls back to all audio files when no name matches.
     */
    fun preferredSelection(files: List<TorrentFileEntry>, preferredFileName: String?): Set<Int> {
        val wanted = preferredFileName
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { raw ->
                val decoded = runCatching { URLDecoder.decode(raw.replace("+", "%20"), "UTF-8") }.getOrNull()
                listOf(raw, decoded.orEmpty())
            }
            .orEmpty()
            .map { it.substringAfterLast('/').lowercase() }
            .filter { it.isNotEmpty() }
        if (wanted.isNotEmpty()) {
            val exact = files.firstOrNull { entry ->
                entry.audio && entry.displayName.lowercase() in wanted
            }
            if (exact != null) return setOf(exact.index)
        }
        return defaultSelection(files)
    }

    /** True when a value is an http(s) URL (used for .torrent links). */
    fun isTorrentUrl(raw: String): Boolean {
        val value = raw.trim()
        return value.startsWith("https://", ignoreCase = true) || value.startsWith("http://", ignoreCase = true)
    }

    fun archiveTorrentUrl(identifier: String): String {
        val clean = identifier.trim().trim('/')
        return "https://archive.org/download/$clean/${clean}_archive.torrent"
    }

    private fun base32ToHex(raw: String): String? {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        var buffer = 0
        var bits = 0
        val output = ArrayList<Byte>(20)
        for (ch in raw.uppercase()) {
            val value = alphabet.indexOf(ch)
            if (value < 0) return null
            buffer = (buffer shl 5) or value
            bits += 5
            if (bits >= 8) {
                bits -= 8
                output += ((buffer shr bits) and 0xFF).toByte()
            }
        }
        if (output.size != 20) return null
        return output.joinToString("") { "%02x".format(it) }
    }
}
