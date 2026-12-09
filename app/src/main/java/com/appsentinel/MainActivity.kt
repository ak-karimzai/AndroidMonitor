package com.appsentinel

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.appsentinel.ui.SentinelViewModel
import com.appsentinel.ui.screens.AccessScreen
import com.appsentinel.ui.screens.AppDetailScreen
import com.appsentinel.ui.screens.AppsScreen
import com.appsentinel.ui.screens.DashboardScreen
import com.appsentinel.ui.screens.NetworkScreen
import com.appsentinel.ui.screens.OnboardingScreen
import com.appsentinel.ui.screens.StorageScreen
import com.appsentinel.ui.theme.SentinelTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val openPkg = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openPkg.value = intent?.getStringExtra(EXTRA_PKG)
        setContent {
            SentinelTheme {
                val pending by openPkg.collectAsState()
                SentinelRoot(pending) { openPkg.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_PKG)?.let { openPkg.value = it }
    }

    companion object {
        const val EXTRA_PKG = "open_pkg"
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("dashboard", "Overview", Icons.Filled.Dashboard),
    Tab("apps", "Apps", Icons.Filled.Apps),
    Tab("network", "Network", Icons.Filled.Public),
    Tab("storage", "Storage", Icons.Filled.Folder),
    Tab("access", "Access", Icons.Filled.Visibility),
)

@Composable
private fun SentinelRoot(openPkg: String?, onPkgHandled: () -> Unit) {
    val vm: SentinelViewModel = viewModel()
    val hasUsage by vm.hasUsage.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }

    if (!hasUsage) {
        OnboardingScreen()
        return
    }

    val nav = rememberNavController()
    val openApp: (String) -> Unit = { pkg -> nav.navigate("app/${Uri.encode(pkg)}") }
    LaunchedEffect(openPkg) {
        if (openPkg != null) {
            openApp(openPkg)
            onPkgHandled()
        }
    }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    Scaffold(
        bottomBar = {
            if (tabs.any { it.route == route }) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = "dashboard", modifier = Modifier.padding(padding)) {
            composable("dashboard") {
                DashboardScreen(vm, onOpenApp = openApp, onNavigate = { r ->
                    nav.navigate(r) {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                })
            }
            composable("apps") { AppsScreen(vm, openApp) }
            composable("network") { NetworkScreen(vm, openApp) }
            composable("storage") { StorageScreen(vm, openApp) }
            composable("access") { AccessScreen(vm, openApp) }
            composable("app/{pkg}", arguments = listOf(navArgument("pkg") { type = NavType.StringType })) { e ->
                val pkg = e.arguments?.getString("pkg") ?: return@composable
                AppDetailScreen(vm, pkg, onBack = { nav.popBackStack() })
            }
        }
    }
}
