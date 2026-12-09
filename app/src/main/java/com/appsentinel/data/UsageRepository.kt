package com.appsentinel.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Context

/** When did the user actually have each app on screen? */
class UsageRepository(context: Context) {
    private val usm = context.getSystemService(UsageStatsManager::class.java)

    fun aggregate(start: Long, end: Long): Map<String, UsageStats> =
        runCatching { usm.queryAndAggregateUsageStats(start, end) }.getOrNull() ?: emptyMap()

    /** Foreground (on-screen) sessions per package within [start, end]. */
    fun sessions(start: Long, end: Long, only: String? = null): Map<String, List<LongRange>> {
        val events = runCatching { usm.queryEvents(start, end) }.getOrNull() ?: return emptyMap()
        val open = HashMap<String, Long>()
        val out = HashMap<String, MutableList<LongRange>>()
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val p = e.packageName ?: continue
            if (only != null && p != only) continue
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> open.putIfAbsent(p, e.timeStamp)
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val s = open.remove(p)
                    when {
                        s != null -> out.getOrPut(p) { mutableListOf() }.add(s..e.timeStamp)
                        // Already on screen before the window started.
                        out[p] == null -> out.getOrPut(p) { mutableListOf() }.add(start..e.timeStamp)
                    }
                }
            }
        }
        open.forEach { (p, s) -> out.getOrPut(p) { mutableListOf() }.add(s..end) }
        return out
    }
}
