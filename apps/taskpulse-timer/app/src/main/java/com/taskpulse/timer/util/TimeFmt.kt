package com.taskpulse.timer.util

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object TimeFmt {
    private val readable = DateTimeFormatter.ofPattern("EEE, MMM d yyyy · h:mm a", Locale.US)
    private val short = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)
    private val timeOnly = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

    /** 1:05:09 or 25:00. */
    fun clock(ms: Long): String {
        val total = (ms.coerceAtLeast(0) + 999) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    /** 1h 30m / 25m / 45s. */
    fun human(ms: Long): String {
        val total = ms.coerceAtLeast(0) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return buildString {
            if (h > 0) append("${h}h")
            if (m > 0) { if (isNotEmpty()) append(' '); append("${m}m") }
            if (h == 0L && s > 0) { if (isNotEmpty()) append(' '); append("${s}s") }
            if (isEmpty()) append("0m")
        }
    }

    fun iso(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        OffsetDateTime.ofInstant(Instant.ofEpochMilli(epochMs), zone).withNano(0)
            .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    fun readable(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        readable.format(Instant.ofEpochMilli(epochMs).atZone(zone))

    fun short(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        short.format(Instant.ofEpochMilli(epochMs).atZone(zone))

    fun time(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        timeOnly.format(Instant.ofEpochMilli(epochMs).atZone(zone))

    fun stamp(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        stamp.format(Instant.ofEpochMilli(epochMs).atZone(zone))

    /** Parses "25m", "1h30m", "1h 30m", "90s", "1:30:00", "25:00" or bare minutes ("25"). */
    fun parseDuration(text: String?): Long? {
        val t = text?.trim()?.lowercase() ?: return null
        if (t.isEmpty()) return null
        t.toLongOrNull()?.let { return it * 60_000 }
        if (':' in t) {
            val parts = t.split(':').map { it.trim().toLongOrNull() ?: return null }
            return when (parts.size) {
                2 -> (parts[0] * 60 + parts[1]) * 1000
                3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000
                else -> null
            }
        }
        val re = Regex("(\\d+)\\s*([hms])")
        val matches = re.findAll(t).toList()
        if (matches.isEmpty()) return null
        var ms = 0L
        for (m in matches) {
            val n = m.groupValues[1].toLong()
            ms += when (m.groupValues[2]) {
                "h" -> n * 3_600_000
                "m" -> n * 60_000
                else -> n * 1000
            }
        }
        return ms
    }

    /** Compact duration for YAML: 1h30m, 25m, 45s. */
    fun compact(ms: Long): String = human(ms).replace(" ", "")
}
