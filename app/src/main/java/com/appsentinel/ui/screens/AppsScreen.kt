package com.appsentinel.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.appsentinel.data.SpecialAccess
import com.appsentinel.risk.RiskLevel
import com.appsentinel.ui.SentinelViewModel

private enum class AppFilter(val label: String) {
    ALL("All"),
    REVIEW("Needs review"),
    BACKGROUND("Background data"),
    TRACKERS("Trackers"),
    ACCESS("Special access"),
    SIDELOADED("Not from a store"),
}

@Composable
fun AppsScreen(vm: SentinelViewModel, onOpenApp: (String) -> Unit) {
    val scan by vm.scan.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(AppFilter.ALL) }

    val list = scan.reports
        .asSequence()
        .filter { settings.showSystem || !it.profile.isSystem }
        .filter {
            query.isBlank() || it.profile.label.contains(query, ignoreCase = true) ||
                it.profile.pkg.contains(query, ignoreCase = true)
        }
        .filter {
            when (filter) {
                AppFilter.ALL -> true
                AppFilter.REVIEW -> it.risk.level >= RiskLevel.HIGH
                AppFilter.BACKGROUND -> it.net.bg > 0
                AppFilter.TRACKERS -> (it.dns?.trackers ?: 0) > 0
                AppFilter.ACCESS -> it.profile.special.any { s -> s != SpecialAccess.QUERY_ALL_PACKAGES }
                AppFilter.SIDELOADED -> it.risk.reasons.any { r -> r.kind == com.appsentinel.risk.ReasonKind.SOURCE }
            }
        }
        .let { seq -> if (filter == AppFilter.BACKGROUND) seq.sortedByDescending { it.net.bg } else seq }
        .toList()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item { ScreenHeader("Apps", "${list.size} shown · sorted by risk") }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text("Search apps") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AppFilter.entries) { f ->
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
                }
            }
        }
        item {
            SwitchRow("Show system apps", "Pre-installed components; scored more leniently", settings.showSystem) {
                vm.setShowSystem(it)
            }
        }
        if (list.isEmpty() && !scan.loading) {
            item {
                Text(
                    "No apps match.", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(list, key = { it.profile.pkg }) { r -> AppRow(r) { onOpenApp(r.profile.pkg) } }
    }
}
