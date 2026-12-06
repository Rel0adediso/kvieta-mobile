package com.kvieta.companion.focus

import java.time.Instant
import java.util.UUID

private const val MINUTE_MILLIS = 60_000L

enum class FocusPhase { WORK, BREAK_READY, BREAK }

data class FocusClock(val wallMillis: Long, val elapsedMillis: Long, val boot: Int?)

data class FocusRoutine(val id: String, val title: String, val workMinutes: Int, val breakMinutes: Int,
    val days: Set<Int> = emptySet())

data class FocusRecord(
    val id: String, val title: String, val startedAt: Instant, val finishedAt: Instant,
    val workMillis: Long, val breakMillis: Long, val completed: Boolean, val includesComputer: Boolean = false,
)

data class FocusSession(
    val id: String,
    val title: String,
    val workMinutes: Int,
    val breakMinutes: Int,
    val startedAt: Instant,
    val phase: FocusPhase,
    val remainingMillis: Long,
    val wallDeadline: Long? = null,
    val elapsedDeadline: Long? = null,
    val boot: Int? = null,
    val workTargetMillis: Long = workMinutes * MINUTE_MILLIS,
    val includesComputer: Boolean = false,
) {
    val running get() = wallDeadline != null

    fun remaining(now: FocusClock): Long {
        val deadline = wallDeadline ?: return remainingMillis
        val elapsed = elapsedDeadline
        val estimate = if (elapsed != null && boot != null && boot == now.boot) elapsed - now.elapsedMillis
            else deadline - now.wallMillis
        return estimate.coerceIn(0, remainingMillis)
    }

    fun resume(now: FocusClock): FocusSession = if (running || phase == FocusPhase.BREAK_READY || remainingMillis == 0L) this
        else copy(wallDeadline = now.wallMillis + remainingMillis,
            elapsedDeadline = now.elapsedMillis + remainingMillis, boot = now.boot)

    fun pause(now: FocusClock): FocusSession =
        copy(remainingMillis = remaining(now), wallDeadline = null, elapsedDeadline = null)

    fun awaitBreak(): FocusSession =
        copy(phase = FocusPhase.BREAK_READY, remainingMillis = breakMinutes * MINUTE_MILLIS,
            wallDeadline = null, elapsedDeadline = null)

    fun startBreak(now: FocusClock): FocusSession =
        if (phase == FocusPhase.BREAK_READY) copy(phase = FocusPhase.BREAK).resume(now) else this

    fun record(now: FocusClock): FocusRecord = FocusRecord(
        id, title, startedAt, Instant.ofEpochMilli(now.wallMillis).coerceAtLeast(startedAt),
        workTargetMillis - if (phase == FocusPhase.WORK) remaining(now) else 0,
        if (phase == FocusPhase.BREAK) breakMinutes * MINUTE_MILLIS - remaining(now) else 0,
        phase != FocusPhase.WORK || remaining(now) == 0L,
        includesComputer,
    )

    companion object {
        fun start(title: String, workMinutes: Int, breakMinutes: Int, now: FocusClock): FocusSession {
            require(workMinutes in 1..180 && breakMinutes in 0..60)
            return FocusSession(UUID.randomUUID().toString(), title.trim().take(80), workMinutes, breakMinutes,
                Instant.ofEpochMilli(now.wallMillis), FocusPhase.WORK, workMinutes * MINUTE_MILLIS).resume(now)
        }
    }
}
