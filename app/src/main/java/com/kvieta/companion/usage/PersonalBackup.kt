package com.kvieta.companion.usage

import com.kvieta.companion.focus.FocusRoutine
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.DayOfWeek
import java.time.LocalTime
import java.util.UUID

internal data class PersonalBackup(val plan: PersonalUsagePlan, val appGoals: Map<String, Int>, val routines: List<FocusRoutine>) {
    fun json(): String = JSONObject().put("type", "kvieta-personal-backup").put("version", 1)
        .put("plan", JSONObject().apply {
            for ((day, item) in plan.days) put(day.name, JSONObject()
                .put("from", item.start.toString()).put("until", item.end.toString()).put("minutes", item.minutes))
        })
        .put("appGoals", JSONObject(appGoals))
        .put("routines", JSONArray(routines.map {
            JSONObject().put("id", it.id).put("title", it.title).put("focus", it.workMinutes)
                .put("break", it.breakMinutes).put("days", JSONArray(it.days.sorted()))
        })).toString(2)

    companion object {
        private const val maximumBytes = 524_288
        fun read(input: InputStream): PersonalBackup {
            val text = ByteArrayOutputStream()
            val block = ByteArray(4096)
            while (true) {
                val count = input.read(block)
                if (count < 0) break
                require(text.size() + count <= maximumBytes)
                text.write(block, 0, count)
            }
            val json = JSONObject(text.toString(Charsets.UTF_8.name()))
            require(json.getString("type") == "kvieta-personal-backup" && json.getInt("version") == 1)
            val plan = json.getJSONObject("plan")
            require(plan.length() <= 7)
            val days = plan.keys().asSequence().associate { key ->
                val item = plan.getJSONObject(key)
                DayOfWeek.valueOf(key) to PhoneDayPlan(LocalTime.parse(item.getString("from")),
                    LocalTime.parse(item.getString("until")), item.getInt("minutes"))
            }
            val targets = json.getJSONObject("appGoals")
            require(targets.length() <= 1000)
            val goals = targets.keys().asSequence().associateWith { key ->
                require(key.length <= 255 && key.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")))
                targets.getInt(key).also { require(it in 1..1440) }
            }
            val array = json.getJSONArray("routines")
            require(array.length() <= 1000)
            val routines = List(array.length()) { index ->
                val item = array.getJSONObject(index)
                val periods = item.getJSONArray("days")
                require(periods.length() <= 7)
                FocusRoutine(UUID.fromString(item.getString("id")).toString(), item.getString("title"),
                    item.getInt("focus"), item.getInt("break"), List(periods.length()) { periods.getInt(it) }.toSet())
                    .also { require(it.title.length in 1..80 && it.title.isNotBlank() && it.workMinutes in 1..180 &&
                        it.breakMinutes in 0..60 && it.days.all { day -> day in 1..7 }) }
            }
            require(routines.distinctBy { it.id }.size == routines.size)
            return PersonalBackup(PersonalUsagePlan(days), goals, routines)
        }
    }
}
