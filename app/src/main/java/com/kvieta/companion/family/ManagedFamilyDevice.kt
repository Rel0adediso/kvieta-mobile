package com.kvieta.companion.family

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import androidx.core.content.edit
import com.kvieta.companion.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import com.kvieta.companion.connection.RelayClient
import com.kvieta.companion.connection.RelaySettings
import java.util.UUID

// Writes that reserve minutes or suspend apps must check the durable commit result.
@SuppressLint("UseKtx")
internal class ManagedFamilyDevice(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("family_budget", Context.MODE_PRIVATE)
    private val manager = app.getSystemService(DevicePolicyManager::class.java)
    private val alarms = requireNotNull(app.getSystemService(AlarmManager::class.java))
    private val admin = ComponentName(app, FamilyDeviceAdmin::class.java)

    val phoneId: String get() = synchronized(gate) {
        prefs.getString("phoneId", null) ?: UUID.randomUUID().toString().replace("-", "").also {
            check(prefs.edit().putString("phoneId", it).commit())
        }
    }

    val exactAlarmsAllowed: Boolean get() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    data class AppOption(val id: String, val name: String)
    data class State(val active: BudgetGrant?, val next: BudgetGrant?, val remainingSeconds: Long,
        val openSeconds: Long, val enforcementError: Boolean)

    private data class Entry(val token: String, val grant: BudgetGrant, val spent: Long)

    @Suppress("DEPRECATION")
    fun eligibleApps(): List<AppOption> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val defaultHome = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val homePackage = app.packageManager.resolveActivity(defaultHome, 0)?.activityInfo?.packageName
        val dialerPackage = app.getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage
        val textPackage = android.provider.Telephony.Sms.getDefaultSmsPackage(app)
        return app.packageManager.queryIntentActivities(launcher, 0).mapNotNull { item ->
            val info = item.activityInfo.applicationInfo
            val name = info.packageName
            if (info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0 ||
                name == app.packageName || name == homePackage || name == dialerPackage || name == textPackage) null
            else AppOption(name, item.loadLabel(app.packageManager).toString())
        }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
    }

    fun importGrant(code: String) = synchronized(gate) {
        val owner = requireNotNull(manager)
        check(isOwner(app))
        val now = now()
        val pinned = prefs.getString("signer", null)
        if (code.trim().startsWith(BudgetGrant.RELEASE_PREFIX)) {
            BudgetGrant.verifyRelease(code, phoneId, requireNotNull(pinned), now)
            require(now >= prefs.getLong("lastReservation", 0) && entries().none { it.grant.endsAt > now })
            check(setSuspended(false))
            for (name in apps()) owner.setUninstallBlocked(admin, name, false)
            if (Build.VERSION.SDK_INT >= 30) owner.setUserControlDisabledPackages(admin, emptyList())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) owner.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_DATE_TIME)
            owner.clearUserRestriction(admin, UserManager.DISALLOW_ADD_USER)
            alarms.cancel(closeIntent())
            check(prefs.edit().remove("apps").remove("allocations").remove("openWall").remove("openElapsed").remove("controlsInstalled")
                .remove("suspended").remove("delivery").remove("deliverySeen").putLong("lastReservation", now).commit())
            FamilyPlanSync.cancel(app)
            return state(now, false)
        }
        val (grants, signer) = BudgetGrant.verifyAllocations(code, phoneId, pinned)
        require(now >= prefs.getLong("lastReservation", 0))
        val outstanding = grants.filter { it.endsAt > now }
        require(outstanding.isNotEmpty() && outstanding.all { it.startsAt <= now + 8 * 86_400L })
        val existing = entries().filter { it.grant.endsAt > now }.toMutableList()
        val selectedApps = grants.first().apps.toSet()
        val enrolledApps = apps()
        if (enrolledApps.isEmpty()) require(eligibleApps().map { it.id }.containsAll(selectedApps))
        else require(enrolledApps == selectedApps)
        for (grant in outstanding) {
            val sameDay = existing.firstOrNull { it.grant.day == grant.day }
            require(sameDay == null || sameDay.grant == grant)
            require(existing.none { it.grant.day != grant.day && it.grant.startsAt < grant.endsAt && grant.startsAt < it.grant.endsAt })
            if (sameDay == null) existing += Entry(code.trim(), grant, 0L)
        }
        check(existing.size <= 8)
        val delivery = BudgetGrant.delivery(code, signer)
        val previousDelivery = prefs.getString("delivery", null)
        require(delivery == null || previousDelivery == null || RelaySettings.parse(JSONObject(previousDelivery)) == delivery)
        val update = prefs.edit().putString("signer", signer).putStringSet("apps", selectedApps)
            .putString("allocations", encode(existing)).putLong("lastReservation", now)
        if (delivery != null) update.putString("delivery", delivery.json().toString())
        check(update.commit())
        if (delivery != null) FamilyPlanSync.schedule(app)
        val result = reconcile()
        check(!result.enforcementError)
        result
    }

    fun hasPlanDelivery(): Boolean = prefs.contains("delivery")

    fun synchronizePlan() {
        val raw = prefs.getString("delivery", null) ?: return
        val target = RelaySettings.parse(JSONObject(raw))
        val code = RelayClient.readFamilyPlan(target)
        synchronized(gate) {
            if (prefs.getString("delivery", null) != raw || prefs.getString("deliverySeen", null) == code) return
            val signer = requireNotNull(prefs.getString("signer", null))
            val verified = BudgetGrant.verifyAllocations(code, phoneId, signer).first
            if (verified.any { it.endsAt > now() }) importGrant(code)
            prefs.edit().putString("deliverySeen", code).apply()
        }
    }

    fun reserve(minutes: Int): State = synchronized(gate) {
        check(isOwner(app) && exactAlarmsAllowed)
        val current = reconcile()
        check(current.openSeconds == 0L && !current.enforcementError)
        val now = now()
        check(now >= prefs.getLong("lastReservation", 0))
        val records = entries()
        val entry = records.singleOrNull { it.grant.covers(now) } ?: error("No active quota")
        val seconds = minutes * 60L
        require(minutes in 1..15 && entry.grant.canReserve(seconds, entry.spent, now))
        // Reserve the entire window before any package is made available.
        val elapsedEnd = SystemClock.elapsedRealtime() + seconds * 1000L
        val recordsWithDebit = records.map { if (it == entry) it.copy(spent = entry.spent + seconds) else it }
        check(prefs.edit().putString("allocations", encode(recordsWithDebit)).putLong("lastReservation", now)
            .putLong("openWall", now + seconds).putLong("openElapsed", elapsedEnd).putInt("boot", bootCount())
            .putBoolean("suspended", false).commit())
        try {
            scheduleClose(now + seconds)
            check(setSuspended(false))
        } catch (failure: Exception) {
            close()
            throw failure
        }
        state(now, false)
    }

    fun close(): State = synchronized(gate) {
        if (!isOwner(app)) return state(now(), false)
        val locked = setSuspended(true)
        if (locked) alarms.cancel(closeIntent())
        else runCatching { scheduleClose(now() + 15) }
        val saved = prefs.edit().remove("openWall").remove("openElapsed").putBoolean("suspended", locked).commit()
        state(now(), !locked || !saved)
    }

    fun reconcile(): State = synchronized(gate) {
        val now = now()
        if (!isOwner(app) || apps().isEmpty()) return state(now, false)
        val state = if ((openSeconds(now) == 0L || !exactAlarmsAllowed) && !prefs.getBoolean("suspended", false))
            close() else state(now, false)
        if (state.enforcementError || prefs.getBoolean("controlsInstalled", false)) return state
        val configured = runCatching { installControls() }.getOrDefault(false)
        state.copy(enforcementError = !configured)
    }

    private fun installControls(): Boolean {
        val owner = requireNotNull(manager)
        if (Build.VERSION.SDK_INT >= 30) {
            owner.setUserControlDisabledPackages(admin, listOf(app.packageName))
            owner.setAutoTimeEnabled(admin, true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) owner.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_DATE_TIME)
        owner.addUserRestriction(admin, UserManager.DISALLOW_ADD_USER)
        for (name in apps()) owner.setUninstallBlocked(admin, name, true)
        return prefs.edit().putBoolean("controlsInstalled", true).commit()
    }

    private fun openSeconds(now: Long): Long {
        if (bootCount() != prefs.getInt("boot", -1) || now < prefs.getLong("lastReservation", 0)) return 0L
        val wallSeconds = prefs.getLong("openWall", 0) - now
        val milliseconds = prefs.getLong("openElapsed", 0) - SystemClock.elapsedRealtime()
        return minOf(wallSeconds, (milliseconds + 999) / 1000).coerceAtLeast(0)
    }

    private fun state(now: Long, enforcementError: Boolean): State {
        val records = runCatching { entries() }.getOrElse { return State(null, null, 0, 0, true) }
        val entry = records.firstOrNull { it.grant.covers(now) }
        return State(entry?.grant, records.firstOrNull { it.grant.startsAt > now }?.grant,
            entry?.grant?.remainingSeconds(entry.spent) ?: 0L, openSeconds(now), enforcementError)
    }

    private fun apps() = prefs.getStringSet("apps", emptySet()).orEmpty()
    private fun setSuspended(value: Boolean): Boolean {
        val names = apps()
        return names.isEmpty() || runCatching {
            requireNotNull(manager).setPackagesSuspended(admin, names.toTypedArray(), value).isEmpty()
        }.getOrDefault(false)
    }

    private fun scheduleClose(seconds: Long) {
        val show = PendingIntent.getActivity(app, 31, Intent(app, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        alarms.setAlarmClock(AlarmManager.AlarmClockInfo(seconds * 1000L, show), closeIntent())
    }

    private fun closeIntent() = PendingIntent.getBroadcast(app, 32, Intent(app, FamilyBudgetReceiver::class.java)
        .setAction(FamilyBudgetReceiver.CLOSE_BUDGET), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun bootCount() = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1)
    private fun now() = System.currentTimeMillis() / 1000L

    private fun entries(): List<Entry> {
        val signer = prefs.getString("signer", null) ?: return emptyList()
        val list = JSONArray(prefs.getString("allocations", "[]"))
        require(list.length() <= 8)
        val claims = mutableMapOf<String, List<BudgetGrant>>()
        return List(list.length()) { index ->
            val value = list.getJSONObject(index)
            val token = value.getString("token")
            val grants = claims.getOrPut(token) { BudgetGrant.verifyAllocations(token, phoneId, signer).first }
            val savedDay = value.optString("day")
            val grant = if (savedDay.isEmpty()) grants.single() else grants.single { it.day.toString() == savedDay }
            val spent = value.getLong("spent")
            require(spent in 0L..grant.phoneMinutes * 60L)
            Entry(token, grant, spent)
        }.sortedBy { it.grant.startsAt }
    }

    private fun encode(entries: List<Entry>) = JSONArray(entries.map {
        JSONObject().put("token", it.token).put("day", it.grant.day.toString()).put("spent", it.spent)
    }).toString()

    companion object {
        private val gate = Any()
        fun isOwner(context: Context): Boolean = Build.VERSION.SDK_INT >= 30 &&
            context.getSystemService(DevicePolicyManager::class.java)?.isDeviceOwnerApp(context.packageName) == true
    }
}
