package com.kvieta.companion.focus

import com.kvieta.companion.connection.PcFocusOutcome
import java.time.Instant
import java.util.Locale

internal enum class FocusDevice { Phone, Computer, Both }

internal data class FocusHistoryEntry(val id: String, val title: String, val finishedAt: Instant,
    val workMillis: Long, val breakMillis: Long, val completed: Boolean, val source: FocusDevice)

internal fun mergeFocusOutcomes(phone: List<FocusRecord>, computer: List<PcFocusOutcome>): List<FocusHistoryEntry> {
    val entries = linkedMapOf<String, FocusHistoryEntry>()
    for (record in phone) {
        val key = record.id.lowercase(Locale.ROOT)
        entries[key] = FocusHistoryEntry(key, record.title, record.finishedAt, record.workMillis, record.breakMillis,
            record.completed, if (record.includesComputer) FocusDevice.Both else FocusDevice.Phone)
    }
    for (record in computer) {
        val key = record.id.lowercase(Locale.ROOT)
        val local = entries[key]
        entries[key] = FocusHistoryEntry(key, local?.title.orEmpty(), maxOf(local?.finishedAt ?: Instant.MIN, record.finishedAt),
            maxOf(local?.workMillis ?: 0L, record.workSeconds * 1000L), local?.breakMillis ?: 0L,
            local?.completed == true || record.completed, if (local != null || record.includesPhone) FocusDevice.Both else FocusDevice.Computer)
    }
    return entries.values.sortedByDescending { it.finishedAt }
}
