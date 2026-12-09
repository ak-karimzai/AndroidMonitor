package com.appsentinel.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.appsentinel.graph

/** Restarts the monitors after a reboot or an app update, if the user left them on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val s = context.graph.prefs.settings.value
        if (!s.autoStart || !(s.dnsWanted || s.storageWanted)) return
        runCatching { MonitorService.sync(context) }
    }
}
