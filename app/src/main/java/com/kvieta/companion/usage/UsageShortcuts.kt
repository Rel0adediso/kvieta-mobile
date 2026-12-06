package com.kvieta.companion.usage

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import com.kvieta.companion.MainActivity
import com.kvieta.companion.R

internal data class LaunchableApp(val id: String, val label: String, val category: Int = R.string.personal_app_category_other)

internal object UsageShortcuts {
    fun apps(context: Context): List<LaunchableApp> {
        val manager = context.packageManager
        return manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { item ->
                LaunchableApp(item.activityInfo.packageName, item.loadLabel(manager).toString(), category(item.activityInfo.applicationInfo))
            }
            .sortedBy { it.label.lowercase() }
    }

    fun labelsFor(context: Context, packageNames: Set<String>): Map<String, LaunchableApp> {
        val manager = context.packageManager
        return packageNames.mapNotNull { name ->
            val info = try {
                if (name == context.packageName) context.applicationInfo else manager.getApplicationInfo(name, 0)
            } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                return@mapNotNull null
            } catch (_: SecurityException) {
                return@mapNotNull null
            }
            val label = info.loadLabel(manager).toString().ifBlank { name }
            name to LaunchableApp(name, label, category(info))
        }.toMap()
    }

    private fun category(info: ApplicationInfo): Int = when (info.category) {
        ApplicationInfo.CATEGORY_GAME, ApplicationInfo.CATEGORY_VIDEO, ApplicationInfo.CATEGORY_AUDIO ->
            R.string.personal_app_category_entertainment
        ApplicationInfo.CATEGORY_SOCIAL -> R.string.personal_app_category_social
        ApplicationInfo.CATEGORY_PRODUCTIVITY -> R.string.personal_app_category_productivity
        else -> R.string.personal_app_category_other
    }

    fun pin(context: Context, application: LaunchableApp): Boolean {
        val shortcuts = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!shortcuts.isRequestPinShortcutSupported) return false
        val intent = Intent(context, MainActivity::class.java).setAction(MainActivity.OPEN_USAGE_SHORTCUT)
            .putExtra(MainActivity.USAGE_APP_ID, application.id)
        val shortcut = ShortcutInfo.Builder(context, "before-${application.id}")
            .setShortLabel(application.label.take(36).ifBlank { context.getString(R.string.usage_shortcut_heading) })
            .setIcon(Icon.createWithResource(context, R.drawable.ic_kvieta))
            .setIntent(intent).build()
        return shortcuts.requestPinShortcut(shortcut, null)
    }

    fun open(context: Context, application: LaunchableApp, minutes: Int): Boolean {
        val target = context.packageManager.getLaunchIntentForPackage(application.id) ?: return false
        context.startActivity(target)
        UsageReminders.startShortcutTimer(context, application.label, minutes)
        return true
    }
}
