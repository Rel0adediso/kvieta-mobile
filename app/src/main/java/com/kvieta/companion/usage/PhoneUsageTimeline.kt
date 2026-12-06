package com.kvieta.companion.usage

import java.time.LocalDate

enum class UsageEventKind { RESUMED, PAUSED, SCREEN_ON, SCREEN_OFF, RESET }

data class PhoneUsageEvent(val at: Long, val kind: UsageEventKind, val packageName: String = "", val activity: String = "")

data class PhoneUsageDay(
    val day: LocalDate,
    val zone: String,
    val observedUntil: Long,
    val screenMillis: Long,
    val applications: Map<String, Long>,
    val timeline: RecordedUsage? = null,
)

object PhoneUsageTimeline {
    fun summarize(
        day: LocalDate, zone: String, from: Long, until: Long, events: List<PhoneUsageEvent>,
    ): PhoneUsageDay? {
        if (until <= from) return null
        val active = mutableSetOf<Pair<String, String>>()
        val applications = mutableMapOf<String, Long>()
        val spans = ArrayList<UsageTimeSpan>()
        var screenOn = true
        var screenMillis = 0L
        var cursor = from
        var observed = false
        val coverageStart = if (events.firstOrNull()?.at?.let { it < from } == true) from
            else events.firstOrNull { it.at in from until until }?.at ?: until

        fun count(untilEvent: Long) {
            val duration = untilEvent - cursor
            if (duration > 0 && screenOn && active.isNotEmpty()) {
                screenMillis += duration
                if (spans.lastOrNull()?.end == cursor)
                    spans[spans.lastIndex] = spans.last().copy(end = untilEvent)
                else spans.add(UsageTimeSpan(cursor, untilEvent))
                active.map { it.first }.toSet().forEach {
                    applications[it] = (applications[it] ?: 0L) + duration
                }
                observed = true
            }
            cursor = untilEvent
        }

        for (event in events) {
            if (event.at >= until) break
            if (event.at >= from) {
                count(event.at)
                observed = true
            }
            val key = event.packageName to event.activity
            when (event.kind) {
                UsageEventKind.RESUMED -> active.add(key)
                UsageEventKind.PAUSED -> if (event.activity.isEmpty()) {
                    active.removeAll { it.first == event.packageName }
                } else active.remove(key)
                UsageEventKind.SCREEN_ON -> screenOn = true
                UsageEventKind.SCREEN_OFF -> screenOn = false
                UsageEventKind.RESET -> { active.clear(); screenOn = false }
            }
        }
        count(until)
        return if (observed) PhoneUsageDay(day, zone, until, screenMillis, applications.toMap(),
            RecordedUsage(coverageStart, until, spans)) else null
    }
}
