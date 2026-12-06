package com.kvieta.companion.focus

import org.junit.Assert.*
import org.junit.Test

class FocusSessionTest {
    @Test fun elapsedTimeSurvivesSleepAndIgnoresWallClockChanges() {
        val start = FocusClock(1_000_000, 200_000, 1)
        val session = FocusSession.start("Study", 5, 2, start)
        assertEquals(240_000, session.remaining(FocusClock(900_000, 260_000, 1)))
        val restarted = FocusClock(1_120_000, 1000, 2)
        assertEquals(180_000, session.remaining(restarted))
        assertEquals(300_000, session.remaining(restarted.copy(wallMillis = 950_000)))
    }

    @Test fun pausesKeepRemainingTimeAndBreakDoesNotAddWorkMinutes() {
        val start = FocusClock(1_000_000, 200_000, 1)
        val run = FocusSession.start("Read", 5, 2, start)
        val paused = run.pause(FocusClock(1_065_000, 265_000, 1))
        val resumed = paused.resume(FocusClock(1_190_000, 390_000, 1))
        val end = FocusClock(1_425_000, 625_000, 1)
        assertEquals(0, resumed.remaining(end))
        val onBreak = resumed.awaitBreak().startBreak(end)
        val record = onBreak.record(FocusClock(1_455_000, 655_000, 1))
        assertEquals(run.id, record.id)
        assertEquals(300_000, record.workMillis)
        assertEquals(30_000, record.breakMillis)
        assertTrue(record.completed)
        assertFalse(run.record(FocusClock(1_001_000, 201_000, 1)).completed)
    }

    @Test fun handedOffHistoryUsesOneSessionAndDoesNotAddCumulativeTimeTwice() {
        val end = java.time.Instant.parse("2026-12-05T09:00:00Z")
        val id = "11111111-1111-1111-1111-111111111111"
        val phone = FocusRecord(id, "local title", end.minusSeconds(900), end.minusSeconds(60), 600_000, 30_000, false)
        val pc = com.kvieta.companion.connection.PcFocusOutcome(id, end, 900, true, true)
        val item = mergeFocusOutcomes(listOf(phone), listOf(pc)).single()
        assertEquals(900_000L, item.workMillis)
        assertEquals(30_000L, item.breakMillis)
        assertEquals(FocusDevice.Both, item.source)
        assertTrue(item.completed)
    }

}
