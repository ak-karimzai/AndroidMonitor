package com.appsentinel.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.appsentinel.data.Perms
import com.appsentinel.ui.components.Hint
import com.appsentinel.ui.components.SectionCard

@Composable
fun OnboardingScreen() {
    val ctx = LocalContext.current
    var notifGranted by remember { mutableStateOf(Perms.hasNotifications(ctx)) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifGranted = it
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Icon(Icons.Filled.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        Text("AppSentinel", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "See which apps use the internet and your files while you are not using them, " +
                "which servers they talk to, and which apps can watch other apps.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SectionCard(
            "1. Usage access (required)",
            subtitle = "Android's own per-app traffic counters, split into foreground and background, " +
                "and which app is on screen. Find AppSentinel in the list and switch it on.",
        ) {
            Button(
                onClick = {
                    openIntent(
                        ctx,
                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${ctx.packageName}")),
                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Open usage access settings") }
        }

        SectionCard(
            "2. Notifications (recommended)",
            subtitle = "Get alerted when an app moves data in the background, contacts trackers with " +
                "your screen off, or gains access to other apps.",
        ) {
            if (notifGranted) {
                Text("Allowed", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            } else {
                OutlinedButton(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Allow notifications") }
            }
        }

        Hint(
            "Everything is analysed on this phone. AppSentinel has no servers and uploads nothing. " +
                "The optional network monitor only passes DNS lookups on to your network's DNS server.",
            icon = Icons.Filled.Lock,
        )
    }
}
