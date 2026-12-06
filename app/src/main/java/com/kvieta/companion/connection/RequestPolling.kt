package com.kvieta.companion.connection

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.kvieta.companion.MainActivity
import com.kvieta.companion.R
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

object RequestPolling {
    private const val NAME = "kvieta-time-requests"
    private const val IMMEDIATE = "kvieta-time-requests-immediate"
    private const val NOTICE_TAG = "kvieta-pc-time-request"
    const val EXTRA_REQUEST_ROOM = "com.kvieta.companion.REQUEST_ROOM"
    const val EXTRA_REQUEST_ID = "com.kvieta.companion.REQUEST_ID"
    private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedule(context: Context) {
        val work = PeriodicWorkRequestBuilder<RequestPollingWorker>(15, TimeUnit.MINUTES)
            .setConstraints(connected).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, work)
    }

    fun refresh(context: Context, queueAfterRunning: Boolean = false) {
        val work = OneTimeWorkRequestBuilder<RequestPollingWorker>().setConstraints(connected).build()
        WorkManager.getInstance(context).enqueueUniqueWork(IMMEDIATE,
            if (queueAfterRunning) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP, work)
    }

    fun storeToken(context: Context, token: String) {
        val preferences = context.getSharedPreferences("kvieta-fcm", Context.MODE_PRIVATE)
        val changed = preferences.getString("fcm_token", null) != token
        if (changed) preferences.edit().putString("fcm_token", token).apply()
        refresh(context, queueAfterRunning = changed)
    }

    fun clearNotice(context: Context, profile: String) {
        val preferences = context.getSharedPreferences(notificationPreferences(profile), Context.MODE_PRIVATE)
        val previous = preferences.getString("last", null) ?: return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancel(NOTICE_TAG + profile, previous.hashCode())
        if (profile == ConnectionProfiles.PRIMARY) manager.cancel(previous.hashCode()) // Earlier versions used untagged request notifications.
        preferences.edit().remove("last").apply()
    }

    private fun notificationPreferences(profile: String) =
        if (profile == ConnectionProfiles.PRIMARY) "request-notifications" else "request-notifications-$profile"

    suspend fun fetchAndNotify(context: Context, isStopped: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        ConnectionProfiles(context).ids().map { fetchForProfile(context, it, isStopped) }.all { it }
    }

    private fun fetchForProfile(context: Context, profile: String, isStopped: Boolean): Boolean {
        val identity = DeviceIdentity(context, profile)
        val remote = runCatching { identity.remote() }.getOrNull() ?: return true
        val fcm = context.getSharedPreferences("kvieta-fcm", Context.MODE_PRIVATE)
        val token = fcm.getString("fcm_token", null)
        val registrationPending = token != null &&
            (fcm.getString("registered_room$profile", null) != remote.room || fcm.getString("registered_token$profile", null) != token)
        val registered = !registrationPending || RelayClient.registerFcmToken(remote, requireNotNull(token)).also { success ->
            if (success && identity.remote()?.room == remote.room) {
                fcm.edit().putString("registered_room$profile", remote.room).putString("registered_token$profile", token).apply()
            }
        }
        var receivedSequence = 0L
        val snapshot = runCatching {
            RelayClient.snapshot(remote, identity.remoteSequence()) {
                identity.acceptRemoteSequence(remote.room, it)
                receivedSequence = it
            }
        }
            .getOrElse {
                if (it is CancellationException) throw it
                if (it is DesktopRejected) {
                    if (!isStopped && identity.clearRevokedRoom(remote.room))
                        com.kvieta.companion.widget.KvietaAppWidgetProvider.updateAll(context)
                    return true
                }
                return false
            }
        if (isStopped || !identity.cacheFromRoom(remote.room, receivedSequence, snapshot)) return true
        val request = snapshot.timeRequest
        if (snapshot.mode != "Family" || request == null || !request.isPending()) {
            clearNotice(context, profile)
            return registered
        }
        if (snapshot.isStale() || identity.pendingDecision()?.requestId == request.id ||
            !androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) return registered
        val preferences = context.getSharedPreferences(notificationPreferences(profile), Context.MODE_PRIVATE)
        val notificationKey = "${remote.room}:${request.id}"
        if (preferences.getString("last", null) == notificationKey) return registered
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = "time-requests"
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(channel,
            context.getString(R.string.request_notification_channel), NotificationManager.IMPORTANCE_HIGH))
        val activity = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_REQUEST_ROOM, remote.room).putExtra(EXTRA_REQUEST_ID, request.id)
        val intent = PendingIntent.getActivity(context, notificationKey.hashCode(), activity,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val notification = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_kvieta)
            .setContentTitle(context.getString(R.string.request_notification_title))
            .setSubText(snapshot.deviceName)
            .setContentText(context.getString(R.string.request_notification_body, request.requestedMinutes))
            .setContentIntent(intent).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(context,
            android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return registered
        clearNotice(context, profile)
        manager.notify(NOTICE_TAG + profile, notificationKey.hashCode(), notification)
        preferences.edit().putString("last", notificationKey).apply()
        return registered
    }
}

class RequestPollingWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val success = RequestPolling.fetchAndNotify(applicationContext, isStopped)
        return if (success) Result.success() else Result.retry()
    }
}
