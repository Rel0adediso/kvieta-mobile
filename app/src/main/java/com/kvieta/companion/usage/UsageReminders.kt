package com.kvieta.companion.usage

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import com.kvieta.companion.MainActivity
import com.kvieta.companion.R
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

internal object UsageReminders {
    private const val PERIODIC = "kvieta-phone-usage"
    private const val SHORTCUT = "kvieta-shortcut-timer"

    fun updateDailySchedule(context: Context, enabled: Boolean) {
        val manager = WorkManager.getInstance(context)
        if (enabled) manager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UsageGoalWorker>(15, TimeUnit.MINUTES).build())
        else manager.cancelUniqueWork(PERIODIC)
    }

    fun startShortcutTimer(context: Context, label: String, minutes: Int) {
        val manager = WorkManager.getInstance(context)
        if (minutes <= 0) {
            manager.cancelUniqueWork(SHORTCUT)
            return
        }
        val work = OneTimeWorkRequestBuilder<ShortcutReminderWorker>()
            .setInputData(workDataOf("label" to label))
            .setInitialDelay(minutes.toLong(), TimeUnit.MINUTES)
            .build()
        manager.enqueueUniqueWork(SHORTCUT, ExistingWorkPolicy.REPLACE, work)
    }

    fun canNotify(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun notify(context: Context, kind: String, title: String, body: String, action: String = MainActivity.OPEN_PHONE_USAGE) {
        if (!canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = "kvieta-phone-reminders"
        manager.createNotificationChannel(NotificationChannel(channel, context.getString(R.string.usage_reminders),
            NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
            .setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(kind, 1, NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_kvieta).setContentTitle(title).setContentText(body)
            .setAutoCancel(true).setContentIntent(open).build())
    }
}

class UsageGoalWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        if (!PhoneUsageCollector.allowed(context) || !UsageReminders.canNotify(context)) return Result.success()
        val store = PhoneUsageStore(context)
        if (!store.hasReminderGoals()) return Result.success()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val day = try { PhoneUsageCollector.refresh(context, store).find { it.day == today && it.zone == zone.id } }
        catch (_: Exception) { return Result.retry() }
        if (day != null) checkGoal(context, store, day)
        return Result.success()
    }

    companion object {
        internal fun checkGoal(context: Context, store: PhoneUsageStore, day: PhoneUsageDay) {
            if (!UsageReminders.canNotify(context)) return
            val target = store.personalPlan().target(day.day, store.targetMinutes)
            if (target > 0) {
                val remaining = target - (day.screenMillis / 60_000L).toInt()
                val stage = when {
                    remaining <= 0 -> 4
                    remaining <= 1 -> 3
                    remaining <= 5 -> 2
                    remaining <= 15 -> 1
                    else -> 0
                }
                if (stage > 0 && store.markNotice(day.day, day.zone, "phone", stage)) {
                    val title = if (stage == 4) R.string.usage_goal_reached else R.string.personal_goal_soon
                    val message = if (stage == 4) context.getString(R.string.usage_goal_notice, target)
                        else context.getString(R.string.personal_goal_left, remaining)
                    UsageReminders.notify(context, "kvieta-phone-goal", context.getString(title), message)
                }
            }
            val reached = store.appGoals().filter { (id, minutes) -> (day.applications[id] ?: 0) >= minutes * 60_000L }
            if (reached.isEmpty()) return
            val labels = UsageShortcuts.apps(context).associate { it.id to it.label }
            for ((id, minutes) in reached) {
                if (store.markNotice(day.day, day.zone, "app-$id", 1)) {
                    UsageReminders.notify(context, "kvieta-app-goal-$id",
                        context.getString(R.string.personal_app_goal_reached),
                        context.getString(R.string.personal_app_goal_notice, labels[id] ?: id, minutes))
                }
            }
        }
    }
}

class ShortcutReminderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val label = inputData.getString("label") ?: return Result.success()
        UsageReminders.notify(context, "kvieta-usage-shortcut", context.getString(R.string.usage_shortcut_time_up),
            context.getString(R.string.usage_shortcut_notice, label))
        return Result.success()
    }
}
