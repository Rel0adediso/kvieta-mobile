package com.kvieta.companion.usage

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class PhoneUsageModel(application: Application) : AndroidViewModel(application) {
    private val store = PhoneUsageStore(application)
    var allowed by mutableStateOf(false); private set
    var sampling by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set
    var days by mutableStateOf(emptyList<PhoneUsageDay>()); private set
    var targetMinutes by mutableStateOf(store.targetMinutes); private set
    var combinedGoalMinutes by mutableStateOf(store.combinedGoalMinutes); private set
    internal var plan by mutableStateOf(store.personalPlan()); private set
    internal var appGoals by mutableStateOf(store.appGoals()); private set
    internal var rhythmResetTime by mutableStateOf(store.rhythmResetTime); private set
    internal var retentionDays by mutableStateOf(store.retentionDays); private set
    private var todayVisible = false
    var openRequested by mutableStateOf(false); private set
    internal var shortcut by mutableStateOf<LaunchableApp?>(null); private set

    fun openReport() {
        openRequested = true
        refreshIfOpened()
    }

    fun closeReport() { openRequested = false }

    internal fun setTodayVisible(visible: Boolean) {
        todayVisible = visible
        if (visible) refreshIfOpened()
    }

    fun refreshIfOpened() {
        if ((!openRequested && !todayVisible) || sampling) return
        sampling = true
        viewModelScope.launch {
            val context = getApplication<Application>()
            try {
                val access = PhoneUsageCollector.allowed(context)
                allowed = access
                days = withContext(Dispatchers.IO) {
                    if (access) {
                        val current = PhoneUsageCollector.refresh(context, store)
                        val zone = java.time.ZoneId.systemDefault()
                        current.firstOrNull { it.day == LocalDate.now(zone) && it.zone == zone.id }
                            ?.let { UsageGoalWorker.checkGoal(context, store, it) }
                        current
                    } else store.days()
                }
                UsageReminders.updateDailySchedule(context, access && store.hasReminderGoals())
                failed = false
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failed = true
            } finally {
                sampling = false
            }
        }
    }

    fun saveGoal(minutes: Int) {
        if (minutes !in 0..1440) return
        targetMinutes = minutes
        store.targetMinutes = minutes
        updateReminderSchedule()
    }

    internal fun dailyTarget(day: LocalDate) = plan.target(day, targetMinutes)

    internal fun savePlan(value: PersonalUsagePlan) {
        store.savePersonalPlan(value)
        plan = value
        updateReminderSchedule()
    }

    internal fun importPlanAndGoals(value: PersonalBackup) {
        savePlan(value.plan)
        appGoals = appGoals + value.appGoals
        store.saveAppGoals(appGoals)
        updateReminderSchedule()
    }

    internal fun saveAppGoal(id: String, minutes: Int) {
        if (id.isBlank() || minutes !in 0..1440) return
        val next = if (minutes == 0) appGoals - id else appGoals + (id to minutes)
        store.saveAppGoals(next)
        appGoals = next
        updateReminderSchedule()
    }

    internal fun resetRhythm() {
        val time = System.currentTimeMillis()
        store.rhythmResetTime = time
        rhythmResetTime = time
    }

    internal fun saveRetention(value: Int) {
        if (sampling || value !in 7..90) return
        store.retentionDays = value
        retentionDays = value
        sampling = true
        viewModelScope.launch {
            try {
                days = withContext(Dispatchers.IO) { store.save(emptyList(), store.collectionStart) }
                failed = false
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failed = true
            } finally {
                sampling = false
            }
        }
    }

    private fun updateReminderSchedule() {
        val context = getApplication<Application>()
        UsageReminders.updateDailySchedule(context, PhoneUsageCollector.allowed(context) && store.hasReminderGoals())
    }

    fun saveCombinedGoal(minutes: Int) {
        if (minutes !in 0..2880) return
        combinedGoalMinutes = minutes
        store.combinedGoalMinutes = minutes
    }

    internal fun targets(profile: String): DeviceMinuteTargets = store.targets(profile)

    internal fun saveTargets(profile: String, targets: DeviceMinuteTargets) = store.saveTargets(profile, targets)

    fun clearHistory() {
        if (sampling) return
        sampling = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { store.clear() }
                days = emptyList()
                failed = false
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failed = true
            } finally {
                sampling = false
            }
        }
    }

    fun openShortcut(packageName: String) {
        val app = UsageShortcuts.apps(getApplication()).find { it.id == packageName }
        shortcut = app
        if (app == null) openReport()
    }

    internal fun chooseTimedApp(app: LaunchableApp) { shortcut = app }

    fun closeShortcut() { shortcut = null }
}
