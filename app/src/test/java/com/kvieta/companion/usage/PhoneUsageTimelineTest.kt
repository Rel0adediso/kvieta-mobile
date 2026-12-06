package com.kvieta.companion.usage

import java.time.LocalDate
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PhoneUsageTimelineTest {
    private val date = LocalDate.parse("2026-12-02")

    @Test fun screenTimeCountsSplitScreenOverlapOnceAndExcludesScreenOff() {
        val events = listOf(
            PhoneUsageEvent(5, UsageEventKind.RESUMED, "reader", "Page"),
            PhoneUsageEvent(10, UsageEventKind.RESUMED, "notes", "Main"),
            PhoneUsageEvent(20, UsageEventKind.SCREEN_OFF),
            PhoneUsageEvent(30, UsageEventKind.SCREEN_ON),
            PhoneUsageEvent(40, UsageEventKind.PAUSED, "notes", "Main"),
            PhoneUsageEvent(50, UsageEventKind.PAUSED, "reader", "Page"),
        )
        val day = requireNotNull(PhoneUsageTimeline.summarize(date, "UTC", 0, 60, events))
        assertEquals(35L, day.screenMillis)
        assertEquals(mapOf("reader" to 35L, "notes" to 20L), day.applications)
    }

    @Test fun midnightClampsActiveWindowAndShutdownStopsIt() {
        val events = listOf(
            PhoneUsageEvent(90, UsageEventKind.RESUMED, "reader"),
            PhoneUsageEvent(115, UsageEventKind.RESET),
            PhoneUsageEvent(125, UsageEventKind.SCREEN_ON),
        )
        val day = requireNotNull(PhoneUsageTimeline.summarize(date, "UTC", 100, 140, events))
        assertEquals(15L, day.screenMillis)
        assertEquals(15L, day.applications["reader"])
        assertNull(PhoneUsageTimeline.summarize(date, "UTC", 100, 140, emptyList()))
    }

    @Test fun pcAndPhoneUseCommonRecordedWindowAndCountOverlapOnce() {
        val anchor = 1_767_000_000L
        val origin = anchor * 1000
        val raw = JSONObject().put("start", anchor).put("until", anchor + 120)
            .put("spans", Base64.getEncoder().encodeToString(byteArrayOf(0, 0, 0, 0, 0, 50, 0, 0, 90, 0, 0, 100)))
        val desktop = requireNotNull(SharedUsageTimeline.fromDesktop(raw))
        val phone = RecordedUsage(origin + 20_000, origin + 110_000, listOf(
            UsageTimeSpan(origin + 30_000, origin + 70_000),
            UsageTimeSpan(origin + 95_000, origin + 107_000),
        ))
        val result = requireNotNull(SharedUsageTimeline.combine(phone, desktop))
        assertEquals(origin + 20_000, result.start)
        assertEquals(origin + 110_000, result.until)
        assertEquals(67_000L, result.uniqueMillis)
        assertEquals(25_000L, result.overlapMillis)
        assertNull(SharedUsageTimeline.combine(phone.copy(start = origin + 121_000, until = origin + 130_000), desktop))
    }

    @Test fun desktopTimelineDoesNotAcceptIntervalsBeyondItsObservation() {
        val raw = JSONObject().put("start", 1_767_000_000L).put("until", 1_767_000_001L)
            .put("spans", Base64.getEncoder().encodeToString(byteArrayOf(0, 0, 0, 0, 0, 2)))
        assertNull(SharedUsageTimeline.fromDesktop(raw))
    }
}
