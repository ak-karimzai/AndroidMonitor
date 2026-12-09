package com.appsentinel.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.appsentinel.data.AppReport
import com.appsentinel.data.SpecialAccess
import com.appsentinel.data.TimeBucket
import com.appsentinel.ui.components.AppIcon
import com.appsentinel.ui.components.RiskBadge
import com.appsentinel.ui.components.StackPoint
import com.appsentinel.ui.components.bytesUnit
import com.appsentinel.ui.formatAgo
import com.appsentinel.ui.formatBytes

@Composable
fun ScreenHeader(title: String, subtitle: String, action: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        action?.invoke()
    }
}

@Composable
fun SwitchRow(title: String, body: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (body != null) {
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
fun AppRow(r: AppReport, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(r.profile.pkg, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                r.profile.label, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                summaryLine(r), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        RiskBadge(r.risk.level, r.risk.score)
    }
}

fun summaryLine(r: AppReport): String = buildList {
    if (r.net.bg > 0) add("${formatBytes(r.net.bg)} in background")
    r.dns?.let { if (it.trackers > 0) add("${it.trackers} tracker${if (it.trackers > 1) "s" else ""}") }
    val power = r.profile.special.count { it != SpecialAccess.QUERY_ALL_PACKAGES }
    if (power > 0) add("$power special access")
    add(if (r.usedInWindow) "used ${formatAgo(r.lastUsed)}" else "not opened")
}.joinToString(" · ")

/** Converts byte buckets to chart points in a readable unit. Returns (points, unit). */
fun bytePoints(
    buckets: List<TimeBucket>,
    label: (TimeBucket) -> String,
    span: (TimeBucket) -> String,
): Pair<List<StackPoint>, String> {
    val max = buckets.maxOfOrNull { it.fg + it.bg } ?: 0L
    val (div, unit) = bytesUnit(max)
    return buckets.map { b ->
        StackPoint(
            label = label(b),
            fg = b.fg / div,
            bg = b.bg / div,
            detail = "${span(b)} · in use ${formatBytes(b.fg)} · background ${formatBytes(b.bg)}",
        )
    } to unit
}

fun openIntent(ctx: Context, vararg intents: Intent) {
    for (i in intents) {
        if (runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}

fun appSettingsIntent(pkg: String) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))

fun accessSettingsIntent(a: SpecialAccess): Intent? = when (a) {
    SpecialAccess.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    SpecialAccess.NOTIFICATION_LISTENER -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    SpecialAccess.DEVICE_ADMIN -> Intent(Settings.ACTION_SECURITY_SETTINGS)
    SpecialAccess.ALL_FILES -> Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
    SpecialAccess.USAGE_ACCESS -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    SpecialAccess.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
    SpecialAccess.INSTALL_PACKAGES -> Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
    SpecialAccess.VPN_PROVIDER -> Intent(Settings.ACTION_VPN_SETTINGS)
    SpecialAccess.QUERY_ALL_PACKAGES -> null
}

val ScreenSpacing = Arrangement.spacedBy(16.dp)
