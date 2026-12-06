package com.kvieta.companion.focus

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import java.util.UUID
import java.time.Instant
import com.kvieta.companion.connection.DesktopFocusTransfer
import com.kvieta.companion.widget.KvietaAppWidgetProvider

internal fun readFocusClock(context: Context): FocusClock {
    val boot = runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT) }.getOrNull()
    return FocusClock(System.currentTimeMillis(), SystemClock.elapsedRealtime(), boot)
}

class FocusModel(application: Application) : AndroidViewModel(application) {
    private val store by lazy { FocusStore(application) }
    private var boot: Int? = null
    private var ticker: Job? = null
    private var inForeground = false
    var openRequested by mutableStateOf(false); private set
    var storageError by mutableStateOf(false); private set
    var data by mutableStateOf(FocusData()); private set
    var remainingMillis by mutableLongStateOf(0); private set
    var loading by mutableStateOf(true); private set
    private var loaded = false

    init {
        viewModelScope.launch {
            val (bootCount, stored) = withContext(Dispatchers.IO) {
                val bootCount = readFocusClock(application).boot
                bootCount to runCatching { store.read() }.getOrNull()
            }
            boot = bootCount
            loaded = stored != null
            storageError = !loaded
            data = stored ?: FocusData()
            remainingMillis = data.active?.remaining(now()) ?: 0
            loading = false
            if (inForeground) tick()
            updateTicker()
        }
    }

    fun setForeground(foreground: Boolean) {
        inForeground = foreground
        if (foreground) tick()
        updateTicker()
    }

    private fun updateTicker() {
        if (!inForeground || data.active?.running != true) {
            ticker?.cancel()
            ticker = null
            return
        }
        if (ticker?.isActive == true) return
        ticker = viewModelScope.launch {
            while (isActive) {
                delay(1000)
                tick()
            }
        }
    }

    fun requestOpen() { openRequested = true }
    fun consumeOpenRequest() { openRequested = false }
    private fun now() = FocusClock(System.currentTimeMillis(), SystemClock.elapsedRealtime(), boot)

    private fun commit(next: FocusData): Boolean {
        if (!loaded) return false
        val before = data.active
        try {
            store.write(next)
        } catch (_: Exception) {
            storageError = true
            return false
        }
        data = next
        remainingMillis = next.active?.remaining(now()) ?: 0
        storageError = false
        if (before != next.active) {
            updateTicker()
            runCatching { FocusReminders.schedule(getApplication(), next.active) }
            KvietaAppWidgetProvider.updateAll(getApplication())
        }
        return true
    }

    private val focusPreferences = application.getSharedPreferences("personal-focus-options", android.content.Context.MODE_PRIVATE)
    var lastDuration by mutableStateOf(
        focusPreferences.getInt("work", 0).takeIf { it in 1..180 }
            ?.let { it to focusPreferences.getInt("rest", 0).coerceIn(0, 60) }
    ); private set

    fun start(title: String, workMinutes: Int, breakMinutes: Int) {
        if (data.active != null || workMinutes !in 1..180 || breakMinutes !in 0..60) return
        if (commit(data.copy(active = FocusSession.start(title, workMinutes, breakMinutes, now())))) {
            focusPreferences.edit().putInt("work", workMinutes).putInt("rest", breakMinutes).apply()
            lastDuration = workMinutes to breakMinutes
        }
    }

    fun receiveFromComputer(transfer: DesktopFocusTransfer): Boolean {
        if (data.active?.id == transfer.focusId || data.history.any { it.id == transfer.focusId }) return true
        if (data.active != null) return false
        val clock = now()
        val active = FocusSession(transfer.focusId, transfer.intention, (transfer.goalSeconds / 60).toInt(), 0,
            Instant.ofEpochMilli(clock.wallMillis), FocusPhase.WORK, (transfer.goalSeconds - transfer.elapsedSeconds) * 1000,
            workTargetMillis = transfer.goalSeconds * 1000L, includesComputer = transfer.elapsedSeconds > 0).resume(clock)
        return commit(data.copy(active = active))
    }

    fun prepareTransferToDesktop(): FocusSession? {
        tick()
        val active = data.active ?: return null
        if (active.phase != FocusPhase.WORK || data.offeredToDesktop != null ||
            active.workTargetMillis % 60_000 != 0L) return null
        val paused = active.pause(now())
        if (paused.remainingMillis == 0L) return null
        return if (commit(data.copy(active = paused, offeredToDesktop = active.id))) paused else null
    }

    fun finishTransferToDesktop(focusId: String): Boolean {
        if (!loaded) return false
        if (data.active == null && data.offeredToDesktop == null) return true
        if (data.offeredToDesktop != focusId || data.active?.id != focusId) return false
        return commit(data.copy(active = null, offeredToDesktop = null))
    }

    fun togglePause() {
        tick()
        val active = data.active ?: return
        if (active.phase == FocusPhase.BREAK_READY || data.offeredToDesktop != null) return
        val time = now()
        commit(data.copy(active = if (active.running) active.pause(time) else active.resume(time)))
    }

    fun startBreak() {
        val active = data.active ?: return
        if (active.phase == FocusPhase.BREAK_READY) commit(data.copy(active = active.startBreak(now())))
    }

    fun finish() {
        val active = data.active ?: return
        if (data.offeredToDesktop != null) return
        finish(active, now())
    }

    private fun finish(active: FocusSession, time: FocusClock) {
        val history = (listOf(active.record(time)) + data.history.filterNot { it.id == active.id }).take(500)
        commit(data.copy(active = null, history = history))
    }

    fun saveRoutine(id: String?, title: String, workMinutes: Int, breakMinutes: Int, days: Set<Int>) {
        val name = title.trim().take(80)
        if (name.isEmpty() || workMinutes !in 1..180 || breakMinutes !in 0..60) return
        val routine = FocusRoutine(id ?: UUID.randomUUID().toString(), name, workMinutes, breakMinutes, days.filter { it in 1..7 }.toSet())
        val existing = data.routines.any { it.id == routine.id }
        val routines = if (existing) data.routines.map { if (it.id == routine.id) routine else it }
            else data.routines + routine
        commit(data.copy(routines = routines))
    }

    internal fun importRoutines(routines: List<FocusRoutine>): Boolean {
        val existing = data.routines.associateBy { it.id }
        val added = routines.filterNot { it.id in existing }
        return added.isEmpty() || commit(data.copy(routines = data.routines + added))
    }

    fun deleteRoutine(id: String) { commit(data.copy(routines = data.routines.filterNot { it.id == id })) }
    fun clearHistory() { commit(data.copy(history = emptyList())) }

    private fun tick() {
        val active = data.active ?: return
        val time = now()
        val remaining = active.remaining(time)
        remainingMillis = remaining
        if (!active.running || remaining > 0) return
        if (active.phase == FocusPhase.WORK && active.breakMinutes > 0) commit(data.copy(active = active.awaitBreak()))
        else finish(active, time)
    }
}
