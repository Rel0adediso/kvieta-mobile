package com.kvieta.companion.connection

import android.content.Context
import java.util.UUID

internal class ConnectionProfiles(context: Context) {
    private val preferences = context.getSharedPreferences("computer-profiles", Context.MODE_PRIVATE)

    fun ids(): List<String> = listOf(PRIMARY) + preferences.getString("additional", "").orEmpty()
        .split(',').filter { it.matches(Regex("[a-f0-9]{32}")) }.distinct()

    fun selected(): String = preferences.getString("selected", PRIMARY)?.takeIf { it in ids() } ?: PRIMARY

    fun select(id: String) {
        require(id in ids())
        check(preferences.edit().putString("selected", id).commit())
    }

    fun add(): String {
        val id = UUID.randomUUID().toString().replace("-", "")
        val additional = (ids().drop(1) + id).joinToString(",")
        check(preferences.edit().putString("additional", additional).putString("selected", id).commit())
        return id
    }

    companion object { const val PRIMARY = "" }
}
