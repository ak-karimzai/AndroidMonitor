package com.appsentinel.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.appsentinel.data.AlertEvent
import com.appsentinel.monitor.MonitorStatus
import com.appsentinel.risk.RiskLevel
import com.appsentinel.ui.Range
import com.appsentinel.ui.SentinelViewModel
import com.appsentinel.ui.components.BarRow
import com.appsentinel.ui.components.HorizontalBarList
import com.appsentinel.ui.components.SectionCard
import com.appsentinel.ui.components.SegmentedBar
import com.appsentinel.ui.components.StackedColumnChart
import com.appsentinel.ui.components.StatTile
import com.appsentinel.ui.components.levelColor
import com.appsentinel.ui.components.levelIcon
import com.appsentinel.ui.formatAgo
import com.appsentinel.ui.formatBytes
import com.appsentinel.ui.formatClock
import com.appsentinel.ui.formatCount
import com.appsentinel.ui.formatDay
import com.appsentinel.ui.theme.LocalViz

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(vm: SentinelViewModel, onOpenApp: (String) -> Unit, onNavigate: (String) -> Unit) {
    val scan by vm.scan.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val monitor by vm.monitor.collectAsStateWithLifecycle()
    val alerts by vm.alerts.collectAsStateWithLifecycle()
    val viz = LocalViz.current
    val reports = scan.reports.filter { settings.showSystem || !it.profile.isSystem }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = ScreenSpacing) {
        item {
            ScreenHeader("AppSentinel", "What your apps do when you're not looking") {
                if (scan.loading) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh") }
                }
            }
        }
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Range.entries.forEachIndexed { i, r ->
                    SegmentedButton(
                        selected = scan.range == r,
                        onClick = { vm.setRange(r) },
                        shape = SegmentedButtonDefaults.itemShape(i, Range.entries.size),
                    ) { Text("Last ${r.label}") }
                }
            }
        }

        item {
            val counts = RiskLevel.entries.associateWith { lvl -> reports.count { it.risk.level == lvl } }
            val review = (counts[RiskLevel.HIGH] ?: 0) + (counts[RiskLevel.CRITICAL] ?: 0)
            val bgTotal = reports.sumOf { it.net.bg }
            val trackerApps = reports.count { (it.dns?.trackers ?: 0) > 0 }
            SectionCard("Overview", subtitle = "${reports.size} apps checked${if (scan.updatedAt > 0) " · updated ${formatAgo(scan.updatedAt)}" else ""}") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Need review", formatCount(review), Modifier.weight(1f).clickable { onNavigate("apps") }, sub = "high or critical")
                    StatTile("Background data", formatBytes(bgTotal), Modifier.weight(1f), sub = "last ${scan.range.label}")
                    StatTile(
                        "Use trackers", if (monitor.dnsRunning || trackerApps > 0) formatCount(trackerApps) else "–",
                        Modifier.weight(1f).clickable { onNavigate("network") },
                        sub = if (monitor.dnsRunning || trackerApps > 0) "apps" else "monitor off",
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text("Risk levels", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                val ordered = listOf(RiskLevel.CRITICAL, RiskLevel.HIGH, RiskLevel.MEDIUM, RiskLevel.LOW)
                SegmentedBar(ordered.map { (counts[it] ?: 0).toFloat() to levelColor(it) })
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ordered.forEach { lvl ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(levelIcon(lvl), contentDescription = null, tint = levelColor(lvl), modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("${lvl.label} ${counts[lvl] ?: 0}", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        item {
            val (points, unit) = bytePoints(
                scan.series,
                label = { if (scan.range == Range.DAY_1) formatClock(it.start) else formatDay(it.start) },
                span = {
                    if (scan.range == Range.DAY_1) "${formatClock(it.start)}–${formatClock(it.end)}" else formatDay(it.start)
                },
            )
            SectionCard("Data: in use vs background", subtitle = "All apps, last ${scan.range.label}") {
                StackedColumnChart(
                    points, fgName = "In use", bgName = "Background", unit = unit,
                    labelEvery = if (scan.range == Range.DAY_1) 3 else 1,
                )
            }
        }

        item {
            val top = reports.filter { it.net.bg > 0 }.sortedByDescending { it.net.bg }.take(6)
            SectionCard("Biggest background users", subtitle = "Data moved while the app was not on screen") {
                if (top.isEmpty()) {
                    Text("No background traffic recorded.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    HorizontalBarList(
                        top.map { BarRow(it.profile.pkg, it.profile.label, it.net.bg.toFloat(), formatBytes(it.net.bg)) },
                        color = viz.background,
                        onClick = onOpenApp,
                    )
                }
            }
        }

        item { MonitorsCard(monitor, settings.dnsWanted, settings.storageWanted, onNavigate) }

        item {
            val review = reports.filter { it.risk.level >= RiskLevel.MEDIUM }.take(6)
            SectionCard("Review these first", subtitle = "Highest risk score") {
                if (review.isEmpty()) {
                    Text("Nothing stands out right now.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    review.forEach { r -> AppRow(r) { onOpenApp(r.profile.pkg) } }
                }
            }
        }

        if (alerts.isNotEmpty()) {
            item {
                SectionCard("Recent alerts") {
                    alerts.take(6).forEach { a -> AlertRow(a, vm::label) { a.pkg?.let(onOpenApp) } }
                }
            }
        }
    }
}

@Composable
private fun MonitorsCard(monitor: MonitorStatus, dnsWanted: Boolean, storageWanted: Boolean, onNavigate: (String) -> Unit) {
    SectionCard("Live monitors", subtitle = "Optional, for per-server and per-file detail") {
        MonitorLine(
            Icons.Filled.Public, "Network monitor",
            when {
                monitor.dnsRunning -> "On · ${formatCount(monitor.lookups)} lookups, ${formatCount(monitor.bgLookups)} in background"
                dnsWanted -> "Starting…"
                else -> "Off · see which servers each app contacts"
            },
        ) { onNavigate("network") }
        MonitorLine(
            Icons.Filled.Folder, "Storage watcher",
            when {
                monitor.storageRunning -> "On · ${formatCount(monitor.fileEvents)} file events"
                storageWanted -> "Starting…"
                else -> "Off · see files created, deleted and opened"
            },
        ) { onNavigate("storage") }
    }
}

@Composable
private fun MonitorLine(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

@Composable
fun AlertRow(a: AlertEvent, label: (String) -> String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        Icon(
            Icons.Filled.NotificationsActive, contentDescription = null,
            tint = LocalViz.current.serious, modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(a.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(formatAgo(a.ts), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
