package com.kvieta.companion.usage

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

internal data class PhoneDayPlan(val start: LocalTime, val end: LocalTime, val minutes: Int) {
    init { require(start < end && minutes in 1..1440) }
}

internal data class ScheduledPhoneDay(val start: LocalDateTime, val end: LocalDateTime, val minutes: Int)

internal data class PersonalUsagePlan(val days: Map<DayOfWeek, PhoneDayPlan> = emptyMap()) {
    fun target(day: LocalDate, fallback: Int): Int =
        if (days.isEmpty()) fallback else days[day.dayOfWeek]?.minutes ?: 0

    fun nextWindow(now: LocalDateTime): ScheduledPhoneDay? = (0L..7L).firstNotNullOfOrNull { offset ->
        val date = now.toLocalDate().plusDays(offset)
        val day = days[date.dayOfWeek] ?: return@firstNotNullOfOrNull null
        val end = date.atTime(day.end)
        if (now >= end) null else ScheduledPhoneDay(date.atTime(day.start), end, day.minutes)
    }
}
