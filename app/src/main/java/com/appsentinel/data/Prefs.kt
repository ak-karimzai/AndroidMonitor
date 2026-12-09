package com.appsentinel.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Settings(
    /** User wants the local DNS-inspection VPN running. */
    val dnsWanted: Boolean = false,
    /** User wants the shared-storage watcher running. */
    val storageWanted: Boolean = false,
    /** Answer lookups for known tracker/ad domains with NXDOMAIN. */
    val blockTrackers: Boolean = false,
    /** Notify immediately when an app contacts a tracker in the background. */
    val realtimeAlerts: Boolean = true,
    /** Restart monitors after reboot. */
    val autoStart: Boolean = true,
    val showSystem: Boolean = false,
    /** Background traffic (MB per scan interval) that triggers an alert. */
    val bgAlertThresholdMb: Int = 20,
    /** Packages whose DNS lookups are refused while they are in the background. */
    val bgBlocked: Set<String> = emptySet(),
)

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("sentinel", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private fun read() = Settings(
        dnsWanted = sp.getBoolean(K_DNS, false),
        storageWanted = sp.getBoolean(K_STORAGE, false),
        blockTrackers = sp.getBoolean(K_BLOCK, false),
        realtimeAlerts = sp.getBoolean(K_RT, true),
        autoStart = sp.getBoolean(K_AUTO, true),
        showSystem = sp.getBoolean(K_SYS, false),
        bgAlertThresholdMb = sp.getInt(K_THRESH, 20),
        bgBlocked = sp.getStringSet(K_BG_BLOCKED, emptySet())!!.toSet(),
    )

    fun update(transform: (Settings) -> Settings) = synchronized(this) {
        val n = transform(_settings.value)
        sp.edit()
            .putBoolean(K_DNS, n.dnsWanted)
            .putBoolean(K_STORAGE, n.storageWanted)
            .putBoolean(K_BLOCK, n.blockTrackers)
            .putBoolean(K_RT, n.realtimeAlerts)
            .putBoolean(K_AUTO, n.autoStart)
            .putBoolean(K_SYS, n.showSystem)
            .putInt(K_THRESH, n.bgAlertThresholdMb)
            .putStringSet(K_BG_BLOCKED, HashSet(n.bgBlocked))
            .apply()
        _settings.value = n
    }

    var lastScanTs: Long
        get() = sp.getLong(K_LAST_SCAN, 0L)
        set(v) = sp.edit().putLong(K_LAST_SCAN, v).apply()

    /** "pkg|ACCESS" entries seen by the previous scan; null before the first scan. */
    var knownAccess: Set<String>?
        get() = if (sp.contains(K_KNOWN)) sp.getStringSet(K_KNOWN, emptySet())!!.toSet() else null
        set(v) = sp.edit().putStringSet(K_KNOWN, HashSet(v ?: emptySet())).apply()

    private companion object {
        const val K_DNS = "dns_wanted"
        const val K_STORAGE = "storage_wanted"
        const val K_BLOCK = "block_trackers"
        const val K_RT = "realtime_alerts"
        const val K_AUTO = "auto_start"
        const val K_SYS = "show_system"
        const val K_THRESH = "bg_threshold_mb"
        const val K_BG_BLOCKED = "bg_blocked"
        const val K_LAST_SCAN = "last_scan"
        const val K_KNOWN = "known_access"
    }
}
