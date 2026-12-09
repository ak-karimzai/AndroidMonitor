package com.appsentinel.monitor

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.PowerManager

/**
 * Keeps track of which app is on screen right now, from the usage-events stream.
 * Used to label each lookup / file event as foreground or background at the moment it happens.
 */
class ForegroundTracker(context: Context) {
    private val usm = context.getSystemService(UsageStatsManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val resumed = HashMap<String, Boolean>()
    private val leftAt = HashMap<String, Long>()
    private var lastResumed: String? = null
    private var lastQuery = 0L

    @Synchronized
    private fun refresh() {
        val now = System.currentTimeMillis()
        if (now - lastQuery < REFRESH_MS) return
        val from = if (lastQuery == 0L) now - 60 * 60_000L else lastQuery - 1_000
        val events = runCatching { usm.queryEvents(from, now) }.getOrNull()
        lastQuery = now
        if (events == null) return
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val p = e.packageName ?: continue
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    resumed[p] = true
                    lastResumed = p
                }
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    resumed[p] = false
                    leftAt[p] = e.timeStamp
                }
            }
        }
    }

    fun screenOn(): Boolean = power.isInteractive

    /** True when [pkg] is on screen, or left the screen less than [graceMs] ago (finishing a request). */
    @Synchronized
    fun isForeground(pkg: String, graceMs: Long = 10_000): Boolean {
        refresh()
        if (resumed[pkg] == true) return true
        val t = leftAt[pkg] ?: return false
        return System.currentTimeMillis() - t < graceMs
    }

    @Synchronized
    fun currentForeground(): String? {
        refresh()
        if (!screenOn()) return null
        return lastResumed?.takeIf { resumed[it] == true }
    }

    private companion object {
        const val REFRESH_MS = 1_500L
    }
}
