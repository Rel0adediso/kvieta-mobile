package com.kvieta.companion.usage

import com.kvieta.companion.focus.FocusRecord
import java.time.LocalDate
import java.time.ZoneId

internal data class WeeklyRhythm(
    val measuredDays: Int,
    val screenMinutes: Long,
    val comparableChangeMinutes: Long?,
    val focusMinutes: Long,
    val completedSessions: Int,
    val focusStreak: Int,
    val protectors: Int,
    val appChanges: List<Pair<String, Long>>,
) {
    companion object {
        fun measure(today: LocalDate, zone: ZoneId, days: List<PhoneUsageDay>, focus: List<FocusRecord>,
                    rhythmResetTime: Long = 0): WeeklyRhythm {
            val start = today.minusDays(6)
            val previousStart = start.minusDays(7)
            val current = days.filter { it.zone == zone.id && it.day in start..today }
            val previous = days.filter { it.zone == zone.id && it.day >= previousStart && it.day < start }
            val focusDays = focus.groupBy { it.finishedAt.atZone(zone).toLocalDate() }
            val thisWeek = focusDays.filterKeys { it in start..today }.values.flatten()
            val completed = focusDays.filterValues { items ->
                items.any { it.completed && it.finishedAt.toEpochMilli() > rhythmResetTime }
            }.keys
            val streak = focusStreak(completed, today)
            val minutes = current.sumOf { it.screenMillis } / 60_000
            val comparable = current.count { it.day < today } == 6 && previous.count { it.day < start.minusDays(1) } == 6
            val previousFull = previous.filter { it.day < start.minusDays(1) }
            val currentFull = current.filter { it.day < today }
            val changes = if (comparable) {
                val totals = mutableMapOf<String, Long>()
                currentFull.forEach { day -> day.applications.forEach { (id, value) -> totals.merge(id, value, Long::plus) } }
                previousFull.forEach { day -> day.applications.forEach { (id, value) -> totals.merge(id, -value, Long::plus) } }
                totals.map { it.key to it.value / 60_000 }.filter { it.second != 0L }
                    .sortedByDescending { kotlin.math.abs(it.second) }.take(3)
            } else emptyList()
            return WeeklyRhythm(current.size, minutes,
                if (comparable) (currentFull.sumOf { it.screenMillis } - previousFull.sumOf { it.screenMillis }) / 60_000 else null,
                thisWeek.sumOf { it.workMillis } / 60_000, thisWeek.count { it.completed }, streak.first, streak.second, changes)
        }
    }
}


internal fun focusStreak(completedDays: Set<LocalDate>, today: LocalDate): Pair<Int, Int> {
    val days = completedDays.filter { it <= today }.sorted()
    if (days.isEmpty()) return 0 to 0
    var run = 0
    var protectors = 0
    var previous: LocalDate? = null
    fun skip(gap: Long) {
        if (gap > protectors) {
            run = 0
            protectors = 0
        } else protectors -= gap.toInt().coerceAtLeast(0)
    }
    for (day in days) {
        previous?.let { skip(java.time.temporal.ChronoUnit.DAYS.between(it, day) - 1) }
        run++
        if (run % 7 == 0) protectors = (protectors + 1).coerceAtMost(2)
        previous = day
    }
    if (days.last() < today) skip(java.time.temporal.ChronoUnit.DAYS.between(days.last(), today) - 1)
    return run to protectors
}
