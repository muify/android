package com.muify.app.ui.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure formatting helpers shared by every Muify screen. No Android framework
 * dependencies so they can be exercised directly in JVM unit tests.
 */

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 3_600_000L
private const val DAY_MS = 86_400_000L
private const val WEEK_MS = 7L * DAY_MS
private const val MONTH_MS = 30L * DAY_MS

/** "2 hr 14 min", "45 min", "1 min" — for total playlist / album length. */
fun formatLongDuration(ms: Long): String {
    if (ms <= 0L) return "0 min"
    val totalMinutes = maxOf(1L, ms / MINUTE_MS)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> "$hours hr $minutes min"
        hours > 0L -> "$hours hr"
        else -> "$minutes min"
    }
}

/** "1 song" / "42 songs". Counts are grouped for readability. */
fun formatTrackCount(count: Int): String {
    val safe = count.coerceAtLeast(0)
    return if (safe == 1) "1 song" else "${formatCount(safe.toLong())} songs"
}

/** "0 B", "532 KB", "14.2 MB", "1.1 GB". */
fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1_048_576L -> "${bytes / 1024L} KB"
        bytes < 1_073_741_824L -> String.format(Locale.US, "%.1f MB", bytes / mb)
        else -> String.format(Locale.US, "%.1f GB", bytes / gb)
    }
}

/**
 * "Just now", "5 min ago", "2 hr ago", "3 days ago", "2 weeks ago", and a
 * "d MMM yyyy" date once the timestamp is ~30 days old. 0 / negative -> "".
 */
fun relativeTime(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (epochMs <= 0L) return ""
    val diff = nowMs - epochMs
    if (diff < MINUTE_MS) return "Just now"
    if (diff < HOUR_MS) {
        val minutes = diff / MINUTE_MS
        return "$minutes min ago"
    }
    if (diff < DAY_MS) {
        val hours = diff / HOUR_MS
        return "$hours hr ago"
    }
    if (diff < MONTH_MS) {
        val days = diff / DAY_MS
        if (diff < WEEK_MS) {
            return if (days == 1L) "1 day ago" else "$days days ago"
        }
        val weeks = diff / WEEK_MS
        return if (weeks == 1L) "1 week ago" else "$weeks weeks ago"
    }
    val formatter = SimpleDateFormat("d MMM yyyy", Locale.US)
    return formatter.format(Date(epochMs))
}

/** Grouping separators, e.g. "1,234,567". */
fun formatCount(count: Long): String = String.format(Locale.US, "%,d", count)

/** Up to two uppercase initials from the first two words; blank-safe. */
fun initialsOf(text: String): String {
    val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return ""
    val out = StringBuilder(2)
    for (word in words) {
        if (out.length >= 2) break
        val ch = word.firstOrNull { it.isLetterOrDigit() } ?: continue
        out.append(ch.uppercaseChar())
    }
    return out.toString()
}

/** 5..11 Good morning, 12..17 Good afternoon, everything else Good evening. */
fun greetingForHour(hour: Int): String {
    val h = ((hour % 24) + 24) % 24
    return when (h) {
        in 5..11 -> "Good morning"
        in 12..17 -> "Good afternoon"
        else -> "Good evening"
    }
}
