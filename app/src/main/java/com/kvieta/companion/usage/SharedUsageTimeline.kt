package com.kvieta.companion.usage

import org.json.JSONObject
import java.util.Base64

data class UsageTimeSpan(val start: Long, val end: Long)

data class RecordedUsage(val start: Long, val until: Long, val spans: List<UsageTimeSpan>)

data class CommonUsage(val start: Long, val until: Long, val uniqueMillis: Long, val overlapMillis: Long)

internal object SharedUsageTimeline {
    fun fromDesktop(raw: JSONObject): RecordedUsage? {
        val start = raw.optLong("start")
        val end = raw.optLong("until")
        val encoded = raw.optString("spans")
        if (start !in 1..253402300800L || end <= start || end - start > 36 * 3600 || encoded.length !in 8..2048)
            return null
        val bytes = try { Base64.getDecoder().decode(encoded) } catch (_: IllegalArgumentException) { return null }
        if (bytes.size % 6 != 0 || bytes.isEmpty()) return null
        val spans = ArrayList<UsageTimeSpan>(bytes.size / 6)
        var previousEnd = 0L
        for (index in bytes.indices step 6) {
            val from = uint24(bytes, index).toLong()
            val until = uint24(bytes, index + 3).toLong()
            if (from < previousEnd || until <= from || until > end - start) return null
            spans.add(UsageTimeSpan((start + from) * 1000, (start + until) * 1000))
            previousEnd = until
        }
        return RecordedUsage(start * 1000, end * 1000, spans)
    }

    fun combine(left: RecordedUsage, right: RecordedUsage): CommonUsage? {
        val start = maxOf(left.start, right.start)
        val until = minOf(left.until, right.until)
        if (until <= start) return null
        fun within(value: RecordedUsage) = value.spans.mapNotNull {
            val from = maxOf(start, it.start)
            val end = minOf(until, it.end)
            if (from < end) UsageTimeSpan(from, end) else null
        }
        val a = within(left)
        val b = within(right)
        val unique = duration(a + b)
        return CommonUsage(start, until, unique, duration(a) + duration(b) - unique)
    }

    private fun duration(values: List<UsageTimeSpan>): Long {
        var end = 0L
        var total = 0L
        for (span in values.sortedBy { it.start }) {
            if (span.end > end) {
                total += span.end - maxOf(end, span.start)
                end = span.end
            }
        }
        return total
    }

    private fun uint24(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 255) shl 16) or ((bytes[offset + 1].toInt() and 255) shl 8) or
            (bytes[offset + 2].toInt() and 255)
}
