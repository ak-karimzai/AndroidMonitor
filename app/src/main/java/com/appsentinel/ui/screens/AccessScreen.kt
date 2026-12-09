package com.appsentinel.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.appsentinel.data.SpecialAccess
import com.appsentinel.ui.SentinelViewModel
import com.appsentinel.ui.components.Hint
import com.appsentinel.ui.components.SectionCard

/** Capabilities that matter even for pre-installed apps; the rest hide system apps unless asked. */
private val ALWAYS_SHOW_SYSTEM = setOf(
    SpecialAccess.ACCESSIBILITY, SpecialAccess.NOTIFICATION_LISTENER, SpecialAccess.DEVICE_ADMIN, SpecialAccess.ALL_FILES,
)

@Composable
fun AccessScreen(vm: SentinelViewModel, onOpenApp: (String) -> Unit) {
    val ctx = LocalContext.current
    val scan by vm.scan.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val groups = SpecialAccess.entries.sortedByDescending { it.points }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader("Access", "Apps that can watch or control other apps") }
        item {
            Hint(
                "These are normal Android features, but each one lets an app look into other apps or your " +
                    "data. Keep only the ones you recognise and still need, and revoke the rest with Manage.",
                icon = Icons.Filled.Visibility,
            )
        }
        items(groups, key = { it.name }) { access ->
            val holders = scan.reports.filter {
                access in it.profile.special && (settings.showSystem || !it.profile.isSystem || access in ALWAYS_SHOW_SYSTEM)
            }
            val manage = accessSettingsIntent(access)
            val manageAction: (@Composable () -> Unit)? = if (manage != null) {
                { TextButton(onClick = { openIntent(ctx, manage) }) { Text("Manage") } }
            } else {
                null
            }
            SectionCard(
                "${access.title} (${holders.size})",
                subtitle = access.explain,
                action = manageAction,
            ) {
                if (holders.isEmpty()) {
                    Text("No apps", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    holders.take(15).forEach { r -> AppRow(r) { onOpenApp(r.profile.pkg) } }
                    if (holders.size > 15) {
                        Text(
                            "and ${holders.size - 15} more (see Apps → Special access)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
