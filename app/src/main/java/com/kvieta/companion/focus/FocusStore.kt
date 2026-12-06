package com.kvieta.companion.focus

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.time.Instant

data class FocusData(
    val active: FocusSession? = null,
    val routines: List<FocusRoutine> = emptyList(),
    val history: List<FocusRecord> = emptyList(),
    val offeredToDesktop: String? = null,
)

internal class FocusStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "focus-v1.json"))

    fun read(): FocusData = synchronized(lock) {
        val text = try { file.readFully().toString(Charsets.UTF_8) }
        catch (_: FileNotFoundException) { return@synchronized FocusData() }
        val root = JSONObject(text)
        FocusData(
            active = root.optJSONObject("active")?.let {
                FocusSession(it.getString("id"), it.getString("title"), it.getInt("work"), it.getInt("rest"),
                    Instant.parse(it.getString("started")), FocusPhase.valueOf(it.getString("phase")), it.getLong("remaining"),
                    it.optLongOrNull("wall"), it.optLongOrNull("elapsed"), it.optLongOrNull("boot")?.toInt(),
                    it.optLong("workTarget", it.getInt("work") * 60_000L), it.optBoolean("includesComputer"))
            },
            routines = root.readItems("routines") {
                val days = it.optJSONArray("days")?.let { values ->
                    (0 until values.length()).map { index -> values.optInt(index) }.filter { day -> day in 1..7 }.toSet()
                }.orEmpty()
                FocusRoutine(it.getString("id"), it.getString("title"), it.getInt("work"), it.getInt("rest"), days)
            },
            history = root.readItems("history") {
                FocusRecord(it.getString("id"), it.getString("title"), Instant.parse(it.getString("started")),
                    Instant.parse(it.getString("finished")), it.getLong("work"), it.getLong("rest"), it.getBoolean("completed"), it.optBoolean("includesComputer"))
            },
            offeredToDesktop = root.optString("offeredToDesktop").takeIf(String::isNotEmpty),
        )
    }

    fun write(data: FocusData): Unit = synchronized(lock) {
        val json = JSONObject().put("active", data.active?.let {
            JSONObject().put("id", it.id).put("title", it.title).put("work", it.workMinutes).put("rest", it.breakMinutes)
                .put("started", it.startedAt.toString()).put("phase", it.phase.name).put("remaining", it.remainingMillis)
                .put("wall", it.wallDeadline).put("elapsed", it.elapsedDeadline).put("boot", it.boot)
                .put("workTarget", it.workTargetMillis).put("includesComputer", it.includesComputer)
        }).put("routines", JSONArray(data.routines.map {
            JSONObject().put("id", it.id).put("title", it.title).put("work", it.workMinutes).put("rest", it.breakMinutes)
                .put("days", JSONArray(it.days.sorted()))
        })).put("history", JSONArray(data.history.map {
            JSONObject().put("id", it.id).put("title", it.title).put("started", it.startedAt.toString())
                .put("finished", it.finishedAt.toString()).put("work", it.workMillis).put("rest", it.breakMillis)
                .put("completed", it.completed).put("includesComputer", it.includesComputer)
        })).put("offeredToDesktop", data.offeredToDesktop)
        val stream = file.startWrite()
        try {
            stream.write(json.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    private fun JSONObject.optLongOrNull(key: String): Long? = if (isNull(key)) null else getLong(key)

    private fun <T> JSONObject.readItems(name: String, parse: (JSONObject) -> T): List<T> {
        val array = optJSONArray(name) ?: return emptyList()
        return List(array.length()) { parse(array.getJSONObject(it)) }
    }

    companion object { private val lock = Any() }
}
