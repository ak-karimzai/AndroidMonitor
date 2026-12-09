package com.appsentinel.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.appsentinel.data.AppInfoRepository
import com.appsentinel.data.DomainCount
import com.appsentinel.risk.PermissionCatalog
import com.appsentinel.risk.ReasonKind
import com.appsentinel.risk.RiskReason
import com.appsentinel.ui.DetailState
import com.appsentinel.ui.SentinelViewModel
import com.appsentinel.ui.components.ActivityTimeline
import com.appsentinel.ui.components.AppIcon
import com.appsentinel.ui.components.Hint
import com.appsentinel.ui.components.RiskBadge
import com.appsentinel.ui.components.ScoreRing
import com.appsentinel.ui.components.SectionCard
import com.appsentinel.ui.components.StackedColumnChart
import com.appsentinel.ui.components.StatTile
import com.appsentinel.ui.components.Tag
import com.appsentinel.ui.components.levelColor
import com.appsentinel.ui.formatAgo
import com.appsentinel.ui.formatBytes
import com.appsentinel.ui.formatClock
import com.appsentinel.ui.theme.LocalViz

@Composable
fun AppDetailScreen(vm: SentinelViewModel, pkg: String, onBack: () -> Unit) {
    LaunchedEffect(pkg) { vm.openDetail(pkg) }
    val detail by vm.detail.collectAsStateWithLifecycle()
    val state = detail?.takeIf { it.pkg == pkg }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text(
                state?.report?.profile?.label ?: vm.label(pkg), style = MaterialTheme.typography.titleLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (state == null || (state.loading && state.report == null)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            DetailContent(vm, state)
        }
    }
}

@Composable
private fun DetailContent(vm: SentinelViewModel, d: DetailState) {
    val ctx = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val monitor by vm.monitor.collectAsStateWithLifecycle()
    val scan by vm.scan.collectAsStateWithLifecycle()
    val r = d.report
    val isUidKey = d.pkg.startsWith("uid:")

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = ScreenSpacing) {
        item {
            SectionCard(r?.profile?.label ?: vm.label(d.pkg), subtitle = d.pkg) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(d.pkg, 56.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        if (r != null) {
                            RiskBadge(r.risk.level)
                            Spacer(Modifier.height(6.dp))
                            val p = r.profile
                            val source = when {
                                p.isSystem -> "Pre-installed system app"
                                p.installer == "com.android.vending" -> "Installed from Google Play"
                                p.installer in AppInfoRepository.TRUSTED_STORES -> "Installed from an app store"
                                else -> "Sideloaded (${p.installer ?: "unknown installer"})"
                            }
                            Text(source, style = MaterialTheme.typography.bodySmall)
                            Text(
                                "Updated ${formatAgo(p.lastUpdate)} · last opened ${if (r.usedInWindow) formatAgo(r.lastUsed) else "not in the last ${scan.range.label}"}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text("Shared system process", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (r != null) ScoreRing(r.risk.score, levelColor(r.risk.level))
                }
                if (!isUidKey) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { openIntent(ctx, appSettingsIntent(d.pkg)) }, modifier = Modifier.weight(1f)) {
                            Text("Permissions & data")
                        }
                        if (r?.profile?.isSystem != true) {
                            OutlinedButton(
                                onClick = { openIntent(ctx, Intent(Intent.ACTION_DELETE, Uri.parse("package:${d.pkg}"))) },
                                modifier = Modifier.weight(1f),
                            ) { Text("Uninstall") }
                        }
                    }
                }
            }
        }

        if (r != null) {
            item {
                SectionCard("Why this score", subtitle = "Each finding adds points, up to 100") {
                    if (r.risk.reasons.isEmpty()) {
                        Text("Nothing suspicious found.", style = MaterialTheme.typography.bodyMedium)
                    }
                    r.risk.reasons.forEach { ReasonRow(it) }
                    if (r.profile.isSystem && r.risk.reasons.isNotEmpty()) {
                        Text(
                            "System app: score reduced by 40% because system components are expected to work in the background.",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }

        item {
            SectionCard("Last 24 hours", subtitle = "Your use vs the app's own activity") {
                ActivityTimeline(
                    start = d.start, end = d.end, sessions = d.sessions, ticks = d.ticks, net = d.net,
                    showLookups = d.ticks.isNotEmpty() || monitor.dnsRunning,
                )
                if (d.ticks.isEmpty() && !monitor.dnsRunning) {
                    Spacer(Modifier.height(10.dp))
                    Hint("Turn on the network monitor (Network tab) to see each server lookup on this timeline.")
                }
            }
        }

        if (r != null) {
            item {
                val (points, unit) = bytePoints(
                    d.net,
                    label = { formatClock(it.start) },
                    span = { "${formatClock(it.start)}–${formatClock(it.end)}" },
                )
                SectionCard("Data usage", subtitle = "Totals for the last ${scan.range.label}; chart for the last 24 hours") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile("In use", formatBytes(r.net.fg), Modifier.weight(1f))
                        StatTile("Background", formatBytes(r.net.bg), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile("Uploaded", formatBytes(r.net.upload), Modifier.weight(1f))
                        StatTile("Wi-Fi / mobile", "${formatBytes(r.net.wifi)} / ${formatBytes(r.net.mobile)}", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(12.dp))
                    StackedColumnChart(points, fgName = "In use", bgName = "Background", unit = unit, labelEvery = 3)
                }
            }
        }

        item {
            SectionCard("Servers contacted", subtitle = "Last 7 days, from the network monitor") {
                if (!isUidKey) {
                    SwitchRow(
                        "Block its lookups in the background",
                        "Stops new connections while you're not using the app. Needs the network monitor; " +
                            "apps with hard-coded addresses or encrypted DNS can still connect.",
                        checked = d.pkg in settings.bgBlocked,
                    ) { vm.setBgBlocked(d.pkg, it) }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
                if (d.domains.isEmpty()) {
                    Text(
                        if (monitor.dnsRunning) "No lookups from this app yet." else "No data: the network monitor is off.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                d.domains.take(40).forEach { DomainRow(it) }
                if (d.domains.size > 40) {
                    Text("and ${d.domains.size - 40} more", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (r != null) {
            item {
                SectionCard("Files in shared storage", subtitle = "Created by this app while the storage watcher ran") {
                    if (d.files.isEmpty()) {
                        Text("None recorded.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    d.files.take(15).forEach { FileEventRow(it, vm::label) {} }
                }
            }
            item { PermissionsCard(r.profile.special.toList(), r.profile.granted, r.profile.requested.size) }
        }
    }
}

private fun reasonIcon(kind: ReasonKind): ImageVector = when (kind) {
    ReasonKind.NETWORK -> Icons.Filled.Public
    ReasonKind.TRACKING -> Icons.Filled.TrackChanges
    ReasonKind.PERMISSION -> Icons.Filled.Key
    ReasonKind.ACCESS -> Icons.Filled.Visibility
    ReasonKind.STORAGE -> Icons.Filled.Folder
    ReasonKind.SOURCE -> Icons.Filled.Download
}

@Composable
private fun ReasonRow(reason: RiskReason) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(reasonIcon(reason.kind), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(reason.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text("+${reason.points}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DomainRow(dc: DomainCount) {
    val viz = LocalViz.current
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(dc.domain, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text("${dc.total}×", style = MaterialTheme.typography.labelLarge)
        }
        if (dc.bg > 0 || dc.tracker != null || dc.blocked > 0) {
            Spacer(Modifier.height(3.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (dc.bg > 0) Tag("${dc.bg} in background", viz.background)
                dc.tracker?.let { Tag("Tracker: $it", viz.serious, Icons.Filled.TrackChanges) }
                if (dc.blocked > 0) Tag("${dc.blocked} blocked", viz.good, Icons.Filled.Block)
            }
        }
    }
}

@Composable
private fun PermissionsCard(special: List<com.appsentinel.data.SpecialAccess>, granted: Set<String>, requested: Int) {
    val perms = granted.mapNotNull { PermissionCatalog.map[it] }.sortedByDescending { it.points }
    SectionCard("Permissions and access", subtitle = "Requests $requested permissions in total") {
        if (special.isEmpty() && perms.isEmpty()) {
            Text("No sensitive permissions granted.", style = MaterialTheme.typography.bodyMedium)
        }
        special.sortedByDescending { it.points }.forEach { s ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(18.dp), tint = LocalViz.current.serious)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(s.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(s.explain, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        perms.forEach { p ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Text(p.label, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
