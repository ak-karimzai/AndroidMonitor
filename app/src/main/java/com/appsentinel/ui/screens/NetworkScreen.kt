package com.appsentinel.ui.screens

import android.app.Activity
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.appsentinel.data.DnsEvent
import com.appsentinel.data.TrackerList
import com.appsentinel.ui.SentinelViewModel
import com.appsentinel.ui.components.AppIcon
import com.appsentinel.ui.components.Hint
import com.appsentinel.ui.components.SectionCard
import com.appsentinel.ui.components.StackedColumnChart
import com.appsentinel.ui.components.StatTile
import com.appsentinel.ui.components.Tag
import com.appsentinel.ui.formatClockSeconds
import com.appsentinel.ui.formatCount
import com.appsentinel.ui.theme.LocalViz

private enum class NetFilter(val label: String) { ALL("All"), BACKGROUND("Background"), SCREEN_OFF("Screen off"), TRACKERS("Trackers"), BLOCKED("Blocked") }

@Composable
fun NetworkScreen(vm: SentinelViewModel, onOpenApp: (String) -> Unit) {
    val ctx = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val monitor by vm.monitor.collectAsStateWithLifecycle()
    val events by vm.dnsEvents.collectAsStateWithLifecycle()
    val perMinute by vm.dnsPerMinute.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(NetFilter.ALL) }
    val viz = LocalViz.current

    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) vm.setDnsMonitor(true)
    }
    fun enable() {
        val consent = VpnService.prepare(ctx)
        if (consent != null) vpnLauncher.launch(consent) else vm.setDnsMonitor(true)
    }

    val shown = events.filter {
        when (filter) {
            NetFilter.ALL -> true
            NetFilter.BACKGROUND -> it.background
            NetFilter.SCREEN_OFF -> it.screenOff
            NetFilter.TRACKERS -> it.tracker != null
            NetFilter.BLOCKED -> it.blocked
        }
    }.filter { settings.showSystem || !it.pkg.startsWith("uid:") }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader("Network", "Which servers each app contacts, as it happens") }
        item {
            SectionCard("Network monitor") {
                SwitchRow(
                    title = if (monitor.dnsRunning) "Monitoring" else "Off",
                    body = "Runs a local VPN that only receives DNS lookups, the names of the servers apps " +
                        "connect to. Other traffic does not go through it. Lookups are passed on to " +
                        (monitor.upstream ?: "your network's own DNS server") + ".",
                    checked = settings.dnsWanted,
                ) { on -> if (on) enable() else vm.setDnsMonitor(false) }
                monitor.warning?.let {
                    Spacer(Modifier.height(4.dp))
                    Hint(it, icon = Icons.Filled.Warning, tint = viz.serious)
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow(
                    "Block known trackers",
                    "Refuse lookups for ${TrackerList.size} advertising and analytics domains (first-party use is allowed).",
                    settings.blockTrackers,
                ) { vm.setBlockTrackers(it) }
                SwitchRow(
                    "Real-time alerts",
                    "Notify when an app contacts a tracker in the background or is busy with the screen off.",
                    settings.realtimeAlerts,
                ) { vm.setRealtimeAlerts(it) }
                SwitchRow("Restart after reboot", null, settings.autoStart) { vm.setAutoStart(it) }
                if (monitor.dnsRunning) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile("Lookups", formatCount(monitor.lookups), Modifier.weight(1f))
                        StatTile("Background", formatCount(monitor.bgLookups), Modifier.weight(1f))
                        StatTile("Blocked", formatCount(monitor.blocked), Modifier.weight(1f))
                    }
                }
            }
        }
        item {
            SectionCard("Lookups per minute", subtitle = "Last 30 minutes") {
                StackedColumnChart(
                    perMinute, fgName = "App in use", bgName = "Background", unit = "",
                    height = 120.dp, labelEvery = 10,
                    emptyText = if (monitor.dnsRunning) "Waiting for lookups…" else "Turn on the monitor to see lookups",
                )
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(NetFilter.entries) { f ->
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
                }
            }
        }
        if (shown.isEmpty()) {
            item {
                Text(
                    if (events.isEmpty()) "No lookups recorded yet." else "No lookups match this filter.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(shown, key = { it.id }) { e -> DnsEventRow(e, vm.label(e.pkg)) { onOpenApp(e.pkg) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DnsEventRow(e: DnsEvent, label: String, onClick: () -> Unit) {
    val viz = LocalViz.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        AppIcon(e.pkg, 32.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(formatClockSeconds(e.ts), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(e.domain, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (e.background || e.screenOff || e.tracker != null || e.blocked) {
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (e.background) Tag("Background", viz.background)
                    if (e.screenOff) Tag("Screen off", viz.background, Icons.Filled.DarkMode)
                    e.tracker?.let { Tag("Tracker: $it", viz.serious, Icons.Filled.TrackChanges) }
                    if (e.blocked) Tag("Blocked", viz.good, Icons.Filled.Block)
                }
            }
        }
    }
}
