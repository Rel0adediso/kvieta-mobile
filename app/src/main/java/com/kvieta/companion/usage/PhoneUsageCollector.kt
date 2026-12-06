package com.kvieta.companion.usage

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import java.time.Instant
import java.time.ZoneId

internal object PhoneUsageCollector {
    fun allowed(context: Context): Boolean =
        context.getSystemService(AppOpsManager::class.java)
            ?.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) ==
            AppOpsManager.MODE_ALLOWED

    fun refresh(context: Context, store: PhoneUsageStore): List<PhoneUsageDay> {
        if (!allowed(context)) return store.days()
        val manager = context.getSystemService(UsageStatsManager::class.java) ?: return store.days()
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val today = now.atZone(zone).toLocalDate()
        val firstDay = today.minusDays(2)
        val collectionStart = store.collectionStart
        val firstMoment = firstDay.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli().coerceAtLeast(collectionStart)
        val lastMoment = now.toEpochMilli()
        if (firstMoment >= lastMoment) return store.days()
        val usage = manager.queryEvents(firstMoment, lastMoment) ?: return store.days()
        val events = ArrayList<PhoneUsageEvent>()
        val raw = UsageEvents.Event()
        while (usage.hasNextEvent() && usage.getNextEvent(raw)) {
            val kind = when (raw.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> UsageEventKind.RESUMED
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> UsageEventKind.PAUSED
                UsageEvents.Event.SCREEN_INTERACTIVE -> UsageEventKind.SCREEN_ON
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> UsageEventKind.SCREEN_OFF
                UsageEvents.Event.DEVICE_SHUTDOWN -> UsageEventKind.RESET
                else -> continue
            }
            val app = raw.packageName.orEmpty()
            if ((kind == UsageEventKind.RESUMED || kind == UsageEventKind.PAUSED) && app.isEmpty()) continue
            events.add(PhoneUsageEvent(raw.timeStamp, kind, app, raw.className.orEmpty()))
        }
        if (!allowed(context)) return store.days()
        val existing = store.days().associateBy { it.day to it.zone }
        val ordered = events.sortedBy { it.at }
        val summaries = (0L..2L).mapNotNull { offset ->
            val day = firstDay.plusDays(offset)
            val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli().coerceAtMost(lastMoment)
            val saved = existing[day to zone.id]
            if (saved != null && saved.observedUntil >= end) null else PhoneUsageTimeline.summarize(
                day, zone.id, day.atStartOfDay(zone).toInstant().toEpochMilli().coerceAtLeast(collectionStart), end, ordered)
        }
        return if (summaries.isEmpty()) store.days() else store.save(summaries, collectionStart)
    }
}
