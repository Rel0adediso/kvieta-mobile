package com.kvieta.companion.focus

import android.content.Context
import androidx.work.*
import com.kvieta.companion.MainActivity
import com.kvieta.companion.R
import com.kvieta.companion.usage.UsageReminders
import com.kvieta.companion.widget.KvietaAppWidgetProvider
import java.util.concurrent.TimeUnit

internal object FocusReminders {
    private const val WORK = "kvieta-focus-alarm"

    fun schedule(context: Context, session: FocusSession?) {
        val manager = WorkManager.getInstance(context)
        val deadline = session?.wallDeadline
        if (session == null || deadline == null) {
            manager.cancelUniqueWork(WORK)
            return
        }
        val delay = session.remaining(readFocusClock(context))
        val request = OneTimeWorkRequestBuilder<FocusReminderWorker>()
            .setInputData(workDataOf("focusId" to session.id, "deadline" to deadline, "phase" to session.phase.name))
            .setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
        manager.enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, request)
    }
}

class FocusReminderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val session = try { FocusStore(context).read().active } catch (_: Exception) { return Result.failure() }
        if (session == null || session.id != inputData.getString("focusId") ||
            session.wallDeadline != inputData.getLong("deadline", -1) || session.phase.name != inputData.getString("phase")) {
            return Result.success()
        }
        if (session.remaining(readFocusClock(context)) > 0) return Result.retry()
        val title = context.getString(if (session.phase == FocusPhase.BREAK) R.string.focus_break_finished else R.string.focus_completed)
        UsageReminders.notify(context, "kvieta-focus", title, context.getString(R.string.focus_reminder_body),
            MainActivity.OPEN_PHONE_FOCUS)
        KvietaAppWidgetProvider.updateAll(context)
        return Result.success()
    }
}
