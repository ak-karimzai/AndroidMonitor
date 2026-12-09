package com.appsentinel.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.appsentinel.data.FileEvent
import com.appsentinel.data.Perms
import com.appsentinel.data.SpecialAccess
import com.appsentinel.ui.SentinelViewModel
import com.appsentinel.ui.components.AppIcon
import com.appsentinel.ui.components.BarRow
import com.appsentinel.ui.components.Hint
import com.appsentinel.ui.components.HorizontalBarList
import com.appsentinel.ui.components.SectionCard
import com.appsentinel.ui.components.StackedColumnChart
import com.appsentinel.ui.components.Tag
import com.appsentinel.ui.formatClockSeconds
import com.appsentinel.ui.theme.LocalViz

private enum class FileFilter(val label: String) { ALL("All"), CREATED("Created"), DELETED("Deleted"), OPENED("Opened"), SCREEN_OFF("Screen off") }

private const val P = "android.permission."
private val MEDIA_READ = setOf(P + "READ_MEDIA_IMAGES", P + "READ_MEDIA_VIDEO", P + "READ_EXTERNAL_STORAGE")

@Composable
fun StorageScreen(vm: SentinelViewModel, onOpenApp: (String) -> Unit) {
    val ctx = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val monitor by vm.monitor.collectAsStateWithLifecycle()
    val scan by vm.scan.collectAsStateWithLifecycle()
    val events by vm.fileEvents.collectAsStateWithLifecycle()
    val perHour by vm.filesPerHour.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(FileFilter.ALL) }
    var hasMedia by remember { mutableStateOf(Perms.hasMediaRead(ctx)) }
    var hasAll by remember { mutableStateOf(Perms.hasAllFiles(ctx)) }
    val viz = LocalViz.current

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val media = Perms.hasMediaRead(ctx)
        val all = Perms.hasAllFiles(ctx)
        if ((media && !hasMedia) || (all && !hasAll)) vm.restartStorageWatch()
        hasMedia = media
        hasAll = all
    }
    val mediaLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasMedia = Perms.hasMediaRead(ctx)
        if (hasMedia) vm.setStorageWatch(true)
    }

    val shown = events.filter {
        when (filter) {
            FileFilter.ALL -> true
            FileFilter.CREATED -> it.kind == "created"
            FileFilter.DELETED -> it.kind == "deleted"
            FileFilter.OPENED -> it.kind == "opened"
            FileFilter.SCREEN_OFF -> it.screenOff
        }
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader("Storage", "Files created, changed, deleted and opened in shared storage") }
        item {
            SectionCard("Storage watcher") {
                SwitchRow(
                    title = if (monitor.storageRunning) "Watching" else "Off",
                    body = "Records changes in shared storage (photos, downloads, documents) and which app made each file.",
                    checked = settings.storageWanted,
                ) { on ->
                    if (on && !hasMedia) mediaLauncher.launch(Perms.mediaPermissions) else vm.setStorageWatch(on)
                }
                monitor.warning?.let { Hint(it, icon = Icons.Filled.Warning, tint = viz.serious) }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                PermissionLine(
                    "Media access",
                    "Required. Lets AppSentinel see new and changed photos, videos and audio, and their owner app.",
                    hasMedia,
                ) { mediaLauncher.launch(Perms.mediaPermissions) }
                if (Build.VERSION.SDK_INT >= 30) {
                    PermissionLine(
                        "All files access (deep watch)",
                        "Optional. Also covers Download and Documents and shows files being opened.",
                        hasAll,
                    ) {
                        openIntent(
                            ctx,
                            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")),
                            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Hint(
                    "Android reports which app created a file, but not which app opened one. For \"opened\" " +
                        "events AppSentinel shows the app that was on screen at that moment: a clue, not proof.",
                )
            }
        }
        item {
            SectionCard("File activity per hour", subtitle = "Last 24 hours") {
                StackedColumnChart(
                    perHour, fgName = "Screen on", bgName = "Screen off", unit = "",
                    height = 120.dp, labelEvery = 6,
                    emptyText = if (monitor.storageRunning) "No file activity yet" else "Turn on the watcher to record file activity",
                )
            }
        }
        item {
            val creators = events.mapNotNull { it.ownerPkg }.groupingBy { it }.eachCount()
                .entries.sortedByDescending { it.value }.take(5)
            if (creators.isNotEmpty()) {
                SectionCard("Most active file creators", subtitle = "From the recorded events") {
                    HorizontalBarList(
                        creators.map { BarRow(it.key, vm.label(it.key), it.value.toFloat(), "${it.value} files") },
                        color = viz.foreground,
                        onClick = onOpenApp,
                    )
                }
            }
        }
        item {
            val visible = scan.reports.filter { settings.showSystem || !it.profile.isSystem }
            val allFiles = visible.filter { SpecialAccess.ALL_FILES in it.profile.special }
            val media = visible.filter { r -> r.profile.granted.any { it in MEDIA_READ } && r !in allFiles }
            SectionCard("Apps that can read your shared files") {
                Text("All files access (${allFiles.size})", style = MaterialTheme.typography.labelLarge)
                if (allFiles.isEmpty()) {
                    Text("None", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                allFiles.forEach { r -> AppRow(r) { onOpenApp(r.profile.pkg) } }
                Spacer(Modifier.height(8.dp))
                Text("Photos and videos (${media.size})", style = MaterialTheme.typography.labelLarge)
                media.take(8).forEach { r -> AppRow(r) { onOpenApp(r.profile.pkg) } }
                if (media.size > 8) {
                    Text("and ${media.size - 8} more", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(FileFilter.entries) { f ->
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
                }
            }
        }
        if (shown.isEmpty()) {
            item {
                Text(
                    if (events.isEmpty()) "No file events recorded yet." else "No events match this filter.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(shown, key = { it.id }) { e -> FileEventRow(e, vm::label) { (e.ownerPkg ?: e.foregroundPkg)?.let(onOpenApp) } }
    }
}

@Composable
private fun PermissionLine(title: String, body: String, granted: Boolean, onGrant: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        if (granted) {
            Icon(Icons.Filled.CheckCircle, contentDescription = "Granted", tint = LocalViz.current.good)
        } else {
            OutlinedButton(onClick = onGrant) { Text("Allow") }
        }
    }
}

private fun kindIcon(kind: String): ImageVector = when (kind) {
    "created" -> Icons.Filled.AddCircle
    "modified" -> Icons.Filled.Edit
    "deleted" -> Icons.Filled.Delete
    "opened" -> Icons.Filled.Visibility
    else -> Icons.AutoMirrored.Filled.DriveFileMove
}

@Composable
fun FileEventRow(e: FileEvent, label: (String) -> String, onClick: () -> Unit) {
    val viz = LocalViz.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (e.ownerPkg != null) {
            AppIcon(e.ownerPkg, 32.dp)
        } else {
            Icon(kindIcon(e.kind), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp).padding(4.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(kindIcon(e.kind), contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text(
                    e.kind.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                )
                Text(formatClockSeconds(e.ts), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(e.path, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val who = when {
                e.ownerPkg != null && e.kind == "deleted" -> "File belonged to ${label(e.ownerPkg)}"
                e.ownerPkg != null -> "By ${label(e.ownerPkg)}"
                e.foregroundPkg != null -> "App unknown · on screen: ${label(e.foregroundPkg)}"
                else -> "App unknown · nothing on screen"
            }
            Text(who, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (e.screenOff) {
                Spacer(Modifier.height(4.dp))
                Tag("Screen off", viz.background, Icons.Filled.DarkMode)
            }
        }
    }
}
