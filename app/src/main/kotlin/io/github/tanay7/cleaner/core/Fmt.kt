package io.github.tanay7.cleaner.core

import java.util.Locale

/** How sizes, counts and ages are written. Sizes are decimal (1 MB = 1,000,000 bytes), as Android's Settings show them. */
object Fmt {
    private val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")

    fun size(bytes: Long): String {
        if (bytes < 1000) return "${bytes.coerceAtLeast(0)} B"
        var v = bytes.toDouble()
        var u = 0
        while (v >= 999.5 && u < units.size - 1) {
            v /= 1000.0
            u++
        }
        val digits = if (v < 9.995) 2 else if (v < 99.95) 1 else 0
        return String.format(Locale.US, "%.${digits}f %s", v, units[u])
    }

    fun count(n: Int, one: String, many: String = one + "s"): String =
        String.format(Locale.US, "%,d %s", n, if (n == 1) one else many)

    fun number(n: Long): String = String.format(Locale.US, "%,d", n)

    fun percent(part: Long, whole: Long): String =
        if (whole <= 0) "0%" else String.format(Locale.US, "%.0f%%", part * 100.0 / whole)

    /** "today", "3 days ago", "5 months ago", "2 years ago". */
    fun age(millis: Long, now: Long = System.currentTimeMillis()): String {
        if (millis <= 0) return "unknown date"
        val days = (now - millis) / 86_400_000L
        return when {
            days < 1 -> "today"
            days < 2 -> "yesterday"
            days < 31 -> "$days days ago"
            days < 365 -> "${days / 30} month${if (days / 30 == 1L) "" else "s"} ago"
            else -> "${days / 365} year${if (days / 365 == 1L) "" else "s"} ago"
        }
    }
}
