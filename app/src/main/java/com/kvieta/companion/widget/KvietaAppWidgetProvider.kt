package com.kvieta.companion.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.kvieta.companion.MainActivity
import com.kvieta.companion.R
import com.kvieta.companion.connection.DeviceIdentity
import com.kvieta.companion.connection.ConnectionProfiles
import com.kvieta.companion.connection.isStale
import com.kvieta.companion.focus.FocusPhase
import com.kvieta.companion.focus.FocusStore
import com.kvieta.companion.focus.readFocusClock

class KvietaAppWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    companion object {
        fun updateAll(context: Context) {
            try {
                val manager = AppWidgetManager.getInstance(context) ?: return
                val ids = manager.getAppWidgetIds(ComponentName(context, KvietaAppWidgetProvider::class.java))
                if (ids != null && ids.isNotEmpty()) {
                    val intent = Intent(context, KvietaAppWidgetProvider::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                    }
                    context.sendBroadcast(intent)
                }
            } catch (_: Exception) {
            }
        }

        fun updateWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_kvieta)

            // Tapping the widget opens MainActivity
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context, 0, openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_container, openAppPendingIntent)

            val snapshot = runCatching { DeviceIdentity(context, ConnectionProfiles(context).selected()).cached() }.getOrNull()
            val focus = if (snapshot == null) runCatching { FocusStore(context).read().active }.getOrNull() else null

            if (focus != null) {
                val value = focus.remaining(readFocusClock(context))
                val state = when {
                    focus.phase == FocusPhase.BREAK_READY -> R.string.focus_break_ready
                    value == 0L && focus.phase == FocusPhase.BREAK -> R.string.focus_break_finished
                    value == 0L -> R.string.focus_completed
                    !focus.running -> R.string.focus_pause
                    focus.phase == FocusPhase.BREAK -> R.string.focus_on_break
                    else -> R.string.focus_heading
                }
                views.setTextViewText(R.id.widget_pc_name, context.getString(R.string.focus_phone_nav))
                views.setInt(R.id.widget_status_badge, "setBackgroundResource", R.drawable.badge_bg_active)
                views.setTextViewText(R.id.widget_status_badge, context.getString(state))
                views.setTextViewText(R.id.widget_time_text, focus.title.ifBlank { context.getString(R.string.focus_heading) })
                views.setTextViewText(R.id.widget_subtext, context.getString(R.string.focus_reminder_body))
                views.setViewVisibility(R.id.widget_action_lock, View.GONE)
                val openFocus = PendingIntent.getActivity(context, 0,
                    openAppIntent.setAction(MainActivity.OPEN_PHONE_FOCUS),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                views.setOnClickPendingIntent(R.id.widget_container, openFocus)
            } else if (snapshot == null) {
                views.setTextViewText(R.id.widget_pc_name, "Kvieta")
                views.setTextViewText(R.id.widget_status_badge, "Bağlantı Yok")
                views.setInt(R.id.widget_status_badge, "setBackgroundResource", R.drawable.badge_bg_locked)
                views.setTextViewText(R.id.widget_time_text, "Eşleştirme Yok")
                views.setTextViewText(R.id.widget_subtext, "Açmak için dokunun")
                views.setViewVisibility(R.id.widget_action_lock, View.GONE)
            } else {
                views.setTextViewText(R.id.widget_pc_name, snapshot.deviceName)
                val isLocked = snapshot.isRemotelyLocked || (snapshot.remainingSeconds != null && snapshot.remainingSeconds == 0L)
                val stale = snapshot.isStale()
                if (stale) {
                    views.setTextViewText(R.id.widget_status_badge, context.getString(R.string.link_old_data))
                    views.setInt(R.id.widget_status_badge, "setBackgroundResource", R.drawable.badge_bg_locked)
                } else if (isLocked) {
                    views.setTextViewText(R.id.widget_status_badge, "Kilitli")
                    views.setInt(R.id.widget_status_badge, "setBackgroundResource", R.drawable.badge_bg_locked)
                } else {
                    views.setTextViewText(R.id.widget_status_badge, "Aktif")
                    views.setInt(R.id.widget_status_badge, "setBackgroundResource", R.drawable.badge_bg_active)
                }

                val timeStr = if (snapshot.remainingSeconds != null) {
                    val totalMinutes = snapshot.remainingSeconds / 60
                    val h = totalMinutes / 60
                    val m = totalMinutes % 60
                    if (h > 0) "Kalan: ${h} sa ${m} dk" else "Kalan: ${m} dk"
                } else {
                    val h = snapshot.usedSeconds / 3600
                    val m = (snapshot.usedSeconds % 3600) / 60
                    "Bugün: ${h} sa ${m} dk"
                }
                views.setTextViewText(R.id.widget_time_text, timeStr)
                val observed = runCatching {
                    val time = java.time.Instant.parse(snapshot.observedAt).atZone(java.time.ZoneId.systemDefault())
                    java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm").format(time)
                }.getOrNull()
                views.setTextViewText(R.id.widget_subtext, observed?.let { context.getString(R.string.link_observed, it) }
                    ?: context.getString(if (stale) R.string.link_old_data else R.string.snapshot_current))

                // Session controls are available on the app's authenticated screen.
                if (!stale && snapshot.canLockRemotely && !snapshot.isRemotelyLocked) {
                    views.setViewVisibility(R.id.widget_action_lock, View.VISIBLE)
                    views.setOnClickPendingIntent(R.id.widget_action_lock, openAppPendingIntent)
                } else {
                    views.setViewVisibility(R.id.widget_action_lock, View.GONE)
                }
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
