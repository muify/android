package com.muify.app.torrent

/** Trackers and web seeds (BEP 19) declared by a .torrent file outside its info dictionary. */
data class TorrentLocators(
    val trackers: List<String> = emptyList(),
    val urlSeeds: List<String> = emptyList(),
)

/**
 * Minimal, bounded bencode reader used to extract announce URLs and web seeds that libtorrent4j's
 * high-level TorrentInfo wrapper does not expose. Malformed input never throws out of [locators].
 */
object TorrentBencode {
    private const val MAX_DEPTH = 24

    fun locators(bytes: ByteArray): TorrentLocators {
        val root = runCatching { decode(bytes) }.getOrNull() as? Map<*, *> ?: return TorrentLocators()
        val trackers = LinkedHashSet<String>()
        stringList(root["announce"]).forEach { trackers += it }
        when (val announceList = root["announce-list"]) {
            is List<*> -> {
                for (tier in announceList) {
                    when (tier) {
                        is List<*> -> stringList(tier).forEach { trackers += it }
                        else -> stringList(tier).forEach { trackers += it }
                    }
                }
            }
            else -> stringList(announceList).forEach { trackers += it }
        }
        val urlSeeds = LinkedHashSet<String>()
        stringList(root["url-list"]).forEach { urlSeeds += it }
        stringList(root["httpseeds"]).forEach { urlSeeds += it }
        return TorrentLocators(
            trackers = trackers.filter { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("udp://") },
            urlSeeds = urlSeeds.filter { it.startsWith("http://") || it.startsWith("https://") },
        )
    }

    private fun stringList(value: Any?): List<String> = when (value) {
        is String -> listOf(value.trim()).filter { it.isNotEmpty() }
        is List<*> -> value.flatMap { stringList(it) }
        else -> emptyList()
    }

    private fun decode(bytes: ByteArray): Any? {
        val cursor = Cursor(bytes)
        return cursor.value(0)
    }

    private class Cursor(private val bytes: ByteArray) {
        private var index = 0

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH || index >= bytes.size) throw IllegalArgumentException("Invalid bencode")
            return when (val ch = bytes[index].toInt().toChar()) {
                'i' -> integer()
                'l' -> list(depth)
                'd' -> dict(depth)
                in '0'..'9' -> string()
                else -> throw IllegalArgumentException("Unexpected bencode token '$ch'")
            }
        }

        private fun integer(): Long {
            index++ // 'i'
            val start = index
            while (index < bytes.size && bytes[index].toInt().toChar() != 'e') index++
            if (index >= bytes.size) throw IllegalArgumentException("Unterminated integer")
            val value = String(bytes, start, index - start, Charsets.US_ASCII).toLongOrNull()
                ?: throw IllegalArgumentException("Invalid integer")
            index++ // 'e'
            return value
        }

        private fun string(): String {
            val start = index
            while (index < bytes.size && bytes[index].toInt().toChar() != ':') index++
            if (index >= bytes.size) throw IllegalArgumentException("Invalid string length")
            val length = String(bytes, start, index - start, Charsets.US_ASCII).toIntOrNull()
                ?: throw IllegalArgumentException("Invalid string length")
            index++ // ':'
            if (length < 0 || index + length > bytes.size) throw IllegalArgumentException("Truncated string")
            val value = String(bytes, index, length, Charsets.UTF_8)
            index += length
            return value
        }

        private fun list(depth: Int): List<Any?> {
            index++ // 'l'
            val items = ArrayList<Any?>()
            while (true) {
                if (index >= bytes.size) throw IllegalArgumentException("Unterminated list")
                if (bytes[index].toInt().toChar() == 'e') {
                    index++
                    return items
                }
                items += value(depth + 1)
            }
        }

        private fun dict(depth: Int): Map<String, Any?> {
            index++ // 'd'
            val result = LinkedHashMap<String, Any?>()
            while (true) {
                if (index >= bytes.size) throw IllegalArgumentException("Unterminated dictionary")
                if (bytes[index].toInt().toChar() == 'e') {
                    index++
                    return result
                }
                val key = string()
                result[key] = value(depth + 1)
            }
        }
    }
}
