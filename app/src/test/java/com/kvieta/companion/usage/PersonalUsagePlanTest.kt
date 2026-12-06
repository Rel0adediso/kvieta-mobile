package com.kvieta.companion.usage

import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class PersonalUsagePlanTest {
    @Test fun scheduleOverridesDefaultAndFindsNextWindowAcrossTheWeek() {
        val monday = LocalDate.of(2026, 11, 30)
        val mondayPlan = PhoneDayPlan(LocalTime.of(9, 0), LocalTime.of(18, 0), 90)
        val plan = PersonalUsagePlan(mapOf(DayOfWeek.MONDAY to mondayPlan))
        assertEquals(45, PersonalUsagePlan().target(monday, 45))
        assertEquals(90, plan.target(monday, 45))
        assertEquals(0, plan.target(monday.plusDays(1), 45))
        assertEquals(monday.atTime(9, 0), plan.nextWindow(monday.atTime(10, 0))?.start)
        assertEquals(monday.plusDays(7).atTime(9, 0), plan.nextWindow(monday.atTime(18, 0))?.start)
    }

    @Test fun reportsDoNotPresentMissingDaysAsAWeeklyImprovement() {
        val today = LocalDate.of(2026, 12, 5)
        val zone = java.time.ZoneOffset.UTC
        val day = PhoneUsageDay(today, zone.id, 0, 120_000, emptyMap())
        val rhythm = WeeklyRhythm.measure(today, zone, listOf(day), emptyList())
        assertEquals(1, rhythm.measuredDays)
        assertEquals(2L, rhythm.screenMinutes)
        assertNull(rhythm.comparableChangeMinutes)
    }

    @Test fun protectorKeepsAStreakThroughOneMissedDay() {
        val first = LocalDate.of(2026, 11, 25)
        val week = (0L..6L).map(first::plusDays).toSet()
        assertEquals(7 to 1, focusStreak(week, first.plusDays(6)))
        assertEquals(8 to 0, focusStreak(week + first.plusDays(8), first.plusDays(8)))
        assertEquals(1 to 0, focusStreak(week + first.plusDays(9), first.plusDays(9)))
    }


    @Test fun backupRoundTripsPlansGoalsAndRoutines() {
        val plan = PersonalUsagePlan(mapOf(DayOfWeek.MONDAY to PhoneDayPlan(LocalTime.of(9, 0), LocalTime.of(18, 0), 90)))
        val routine = com.kvieta.companion.focus.FocusRoutine("11111111-1111-1111-1111-111111111111", "Ders", 25, 5, setOf(1))
        val backup = PersonalBackup(plan, mapOf("com.example.app" to 30), listOf(routine))
        assertEquals(backup, PersonalBackup.read(backup.json().byteInputStream()))
    }

}
