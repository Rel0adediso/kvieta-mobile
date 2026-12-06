package com.kvieta.companion.usage

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

internal data class DeviceMinuteTargets(val phoneMinutes: Int, val computerMinutes: Int)

internal class PhoneUsageStore(context: Context) {
    private val data = AtomicFile(File(context.noBackupFilesDir, "phone-usage-v1.json"))
    private val settings = context.getSharedPreferences("phone-usage", Context.MODE_PRIVATE)

    var targetMinutes: Int
        get() = settings.getInt("targetMinutes", 0)
        set(value) { settings.edit().putInt("targetMinutes", value).apply() }
    var combinedGoalMinutes: Int
        get() = settings.getInt("combinedGoalMinutes", 0)
        set(value) { settings.edit().putInt("combinedGoalMinutes", value).apply() }
    val collectionStart: Long get() = settings.getLong("collectionStart", 0L)

    var rhythmResetTime: Long
        get() = settings.getLong("rhythmResetTime", 0L)
        set(value) { settings.edit().putLong("rhythmResetTime", value).apply() }

    var retentionDays: Int
        get() = settings.getInt("retentionDays", 60).coerceIn(7, 90)
        set(value) { require(value in 7..90); settings.edit().putInt("retentionDays", value).apply() }

    fun personalPlan(): PersonalUsagePlan {
        val json = runCatching { JSONObject(settings.getString("personalPlan", "{}") ?: "{}") }.getOrNull()
            ?: return PersonalUsagePlan()
        return PersonalUsagePlan(DayOfWeek.entries.mapNotNull { day ->
            val item = json.optJSONObject(day.name) ?: return@mapNotNull null
            runCatching { day to PhoneDayPlan(LocalTime.parse(item.getString("start")),
                LocalTime.parse(item.getString("end")), item.getInt("minutes")) }.getOrNull()
        }.toMap())
    }

    fun savePersonalPlan(plan: PersonalUsagePlan) {
        val json = JSONObject()
        for ((day, item) in plan.days) {
            json.put(day.name, JSONObject().put("start", item.start.toString())
                .put("end", item.end.toString()).put("minutes", item.minutes))
        }
        settings.edit().putString("personalPlan", json.toString()).apply()
    }

    fun appGoals(): Map<String, Int> {
        val json = runCatching { JSONObject(settings.getString("appGoals", "{}") ?: "{}") }.getOrNull()
            ?: return emptyMap()
        return json.keys().asSequence().mapNotNull { id ->
            json.optInt(id).takeIf { it in 1..1440 }?.let { id to it }
        }.toMap()
    }

    fun saveAppGoals(value: Map<String, Int>) {
        settings.edit().putString("appGoals", JSONObject(value).toString()).apply()
    }

    fun hasReminderGoals() = targetMinutes > 0 || personalPlan().days.isNotEmpty() || appGoals().isNotEmpty()

    fun targets(profile: String): DeviceMinuteTargets = synchronized(lock) {
        DeviceMinuteTargets(settings.getInt("phoneLimit-$profile", 0), settings.getInt("computerLimit-$profile", 0))
    }

    fun saveTargets(profile: String, targets: DeviceMinuteTargets): Unit = synchronized(lock) {
        require(targets.phoneMinutes in 0..1440 && targets.computerMinutes in 0..1440)
        settings.edit().putInt("phoneLimit-$profile", targets.phoneMinutes)
            .putInt("computerLimit-$profile", targets.computerMinutes).apply()
    }

    fun markNotice(day: LocalDate, zone: String, goal: String, stage: Int): Boolean = synchronized(lock) {
        val date = "$day/$zone"
        if (goal == "phone" && settings.getString("lastNotice", null) == date) return@synchronized false
        val key = "notice-$goal"
        val previous = settings.getString(key, "")?.takeIf { it.startsWith("$date/") }
            ?.substringAfterLast('/')?.toIntOrNull()
        if (previous != null && previous >= stage) return@synchronized false
        settings.edit().putString(key, "$date/$stage").commit()
    }

    fun days(): List<PhoneUsageDay> = synchronized(lock) {
        val contents = try { data.readFully().toString(Charsets.UTF_8) }
        catch (_: FileNotFoundException) { return@synchronized emptyList() }
        val days = JSONArray(contents)
        List(days.length()) { index ->
            val item = days.getJSONObject(index)
            val apps = item.getJSONObject("apps")
            PhoneUsageDay(LocalDate.parse(item.getString("day")), item.getString("zone"),
                item.getLong("observedUntil"), item.getLong("screen"),
                apps.keys().asSequence().associateWith { apps.getLong(it) },
                item.optJSONObject("timeline")?.let { value ->
                    val spans = value.getJSONArray("spans")
                    RecordedUsage(value.getLong("start"), item.getLong("observedUntil"),
                        List(spans.length()) { offset ->
                            val span = spans.getJSONArray(offset)
                            UsageTimeSpan(span.getLong(0), span.getLong(1))
                        })
                })
        }
    }

    fun save(sampled: List<PhoneUsageDay>, startedAt: Long): List<PhoneUsageDay> = synchronized(lock) {
        if (startedAt != collectionStart) return@synchronized days()
        val previous = days().associateBy { it.day to it.zone }.toMutableMap()
        sampled.forEach { value ->
            val key = value.day to value.zone
            if (value.observedUntil >= (previous[key]?.observedUntil ?: Long.MIN_VALUE)) previous[key] = value
        }
        val retained = previous.values.sortedByDescending { it.observedUntil }.take(retentionDays)
        val content = JSONArray(retained.map { day ->
            JSONObject().put("day", day.day.toString()).put("zone", day.zone)
                .put("observedUntil", day.observedUntil).put("screen", day.screenMillis).put("apps", JSONObject(day.applications))
                .put("timeline", day.timeline?.let { timeline ->
                    JSONObject().put("start", timeline.start).put("spans", JSONArray(timeline.spans.map {
                        JSONArray().put(it.start).put(it.end)
                    }))
                })
        })
        val stream = data.startWrite()
        try {
            stream.write(content.toString().toByteArray(Charsets.UTF_8))
            data.finishWrite(stream)
        } catch (error: Exception) {
            data.failWrite(stream)
            throw error
        }
        retained
    }

    fun clear() = synchronized(lock) {
        check(settings.edit().putLong("collectionStart", System.currentTimeMillis()).commit())
        data.delete()
    }

    companion object { private val lock = Any() }
}
