package com.appsentinel.data

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import java.util.concurrent.ConcurrentHashMap

/** Reads installed apps, their granted permissions and the "special access" they hold over other apps. */
class AppInfoRepository(private val context: Context) {
    private val pm: PackageManager = context.packageManager
    private val appOps = context.getSystemService(AppOpsManager::class.java)
    private val uidPackages = ConcurrentHashMap<Int, List<String>>()
    private val labels = ConcurrentHashMap<String, String>()
    private val systemFlags = ConcurrentHashMap<String, Boolean>()

    @Volatile private var cache: List<AppProfile>? = null
    @Volatile private var cacheTs = 0L

    @Synchronized
    fun loadProfiles(force: Boolean = false): List<AppProfile> {
        val now = System.currentTimeMillis()
        cache?.let { if (!force && now - cacheTs < 60_000) return it }

        val packages: List<PackageInfo> = if (Build.VERSION.SDK_INT >= 33) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        }

        val accessibility = enabledAccessibilityPackages()
        val notificationListeners = runCatching { NotificationManagerCompat.getEnabledListenerPackages(context) }
            .getOrDefault(emptySet())
        val admins = runCatching {
            context.getSystemService(DevicePolicyManager::class.java)?.activeAdmins?.map { it.packageName }?.toSet()
        }.getOrNull() ?: emptySet()
        val vpnProviders = runCatching {
            pm.queryIntentServices(Intent(VpnService.SERVICE_INTERFACE), 0)
                .filter { it.serviceInfo?.permission == Manifest.permission.BIND_VPN_SERVICE }
                .map { it.serviceInfo.packageName }.toSet()
        }.getOrDefault(emptySet())
        val bootReceivers = runCatching {
            pm.queryBroadcastReceivers(Intent(Intent.ACTION_BOOT_COMPLETED), 0)
                .map { it.activityInfo.packageName }.toSet()
        }.getOrDefault(emptySet())

        val out = ArrayList<AppProfile>(packages.size)
        for (info in packages) {
            val ai = info.applicationInfo ?: continue
            val pkg = info.packageName
            if (pkg == context.packageName) continue
            val requested = info.requestedPermissions?.toSet() ?: emptySet()
            val flags = info.requestedPermissionsFlags
            val granted = HashSet<String>()
            info.requestedPermissions?.forEachIndexed { i, perm ->
                if (flags != null && i < flags.size && (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) {
                    granted += perm
                }
            }
            val uid = ai.uid
            val special = HashSet<SpecialAccess>()
            if (pkg in accessibility) special += SpecialAccess.ACCESSIBILITY
            if (pkg in notificationListeners) special += SpecialAccess.NOTIFICATION_LISTENER
            if (pkg in admins) special += SpecialAccess.DEVICE_ADMIN
            if (pkg in vpnProviders) special += SpecialAccess.VPN_PROVIDER
            if (PERM_USAGE in requested && opAllowed(AppOpsManager.OPSTR_GET_USAGE_STATS, uid, pkg, PERM_USAGE in granted)) {
                special += SpecialAccess.USAGE_ACCESS
            }
            if (PERM_ALL_FILES in requested && opAllowed(OP_ALL_FILES, uid, pkg, PERM_ALL_FILES in granted)) {
                special += SpecialAccess.ALL_FILES
            }
            if (PERM_OVERLAY in requested && opAllowed(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, uid, pkg, PERM_OVERLAY in granted)) {
                special += SpecialAccess.OVERLAY
            }
            if (PERM_INSTALL in requested && opAllowed(OP_INSTALL, uid, pkg, false)) {
                special += SpecialAccess.INSTALL_PACKAGES
            }
            if (PERM_QUERY_ALL in requested) special += SpecialAccess.QUERY_ALL_PACKAGES

            val label = labels.getOrPut(pkg) { ai.loadLabel(pm).toString() }
            out += AppProfile(
                pkg = pkg,
                label = label,
                uid = uid,
                isSystem = (ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0,
                installer = installerOf(pkg),
                firstInstall = info.firstInstallTime,
                lastUpdate = info.lastUpdateTime,
                targetSdk = ai.targetSdkVersion,
                requested = requested,
                granted = granted,
                special = special,
                startsAtBoot = pkg in bootReceivers,
            )
        }
        cache = out
        cacheTs = now
        return out
    }

    fun isSystem(pkg: String): Boolean = systemFlags.getOrPut(pkg) {
        runCatching {
            val f = pm.getApplicationInfo(pkg, 0).flags
            (f and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
        }.getOrDefault(false)
    }

    fun packagesForUid(uid: Int): List<String> =
        uidPackages.getOrPut(uid) { pm.getPackagesForUid(uid)?.toList() ?: emptyList() }

    /** Stable key for a uid: its first package name, or "uid:N" for system uids without packages. */
    fun keyForUid(uid: Int): String {
        if (uid in 0 until Process.FIRST_APPLICATION_UID) return "uid:$uid"
        return packagesForUid(uid).firstOrNull() ?: "uid:$uid"
    }

    fun label(pkg: String): String {
        if (pkg.startsWith("uid:")) {
            val uid = pkg.removePrefix("uid:").toIntOrNull() ?: -1
            return when (uid) {
                -1 -> "Unknown app"
                0 -> "Android system (root)"
                1000 -> "Android system"
                1051 -> "Android DNS resolver"
                else -> "Android system (uid $uid)"
            }
        }
        return labels.getOrPut(pkg) {
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        }
    }

    private fun installerOf(pkg: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) {
            pm.getInstallSourceInfo(pkg).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(pkg)
        }
    }.getOrNull()

    private fun opAllowed(op: String, uid: Int, pkg: String, permissionGranted: Boolean): Boolean {
        val mode = runCatching { appOps.unsafeCheckOpNoThrow(op, uid, pkg) }.getOrNull() ?: return permissionGranted
        return when (mode) {
            AppOpsManager.MODE_ALLOWED, AppOpsManager.MODE_FOREGROUND -> true
            AppOpsManager.MODE_DEFAULT -> permissionGranted
            else -> false
        }
    }

    private fun enabledAccessibilityPackages(): Set<String> {
        val fromManager = runCatching {
            context.getSystemService(AccessibilityManager::class.java)
                .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .mapNotNull { it.resolveInfo?.serviceInfo?.packageName }
        }.getOrDefault(emptyList())
        val fromSettings = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.split(':')?.mapNotNull { it.substringBefore('/', "").ifBlank { null } }
        }.getOrNull() ?: emptyList()
        return (fromManager + fromSettings).toSet()
    }

    companion object {
        const val PERM_USAGE = "android.permission.PACKAGE_USAGE_STATS"
        const val PERM_ALL_FILES = "android.permission.MANAGE_EXTERNAL_STORAGE"
        const val PERM_OVERLAY = "android.permission.SYSTEM_ALERT_WINDOW"
        const val PERM_INSTALL = "android.permission.REQUEST_INSTALL_PACKAGES"
        const val PERM_QUERY_ALL = "android.permission.QUERY_ALL_PACKAGES"
        const val OP_ALL_FILES = "android:manage_external_storage"
        const val OP_INSTALL = "android:request_install_packages"

        /** Installers we treat as an app store. Anything else (or none) counts as sideloaded. */
        val TRUSTED_STORES = setOf(
            "com.android.vending",
            "com.amazon.venezia",
            "com.sec.android.app.samsungapps",
            "com.huawei.appmarket",
            "com.xiaomi.market",
            "com.xiaomi.mipicks",
            "com.heytap.market",
            "com.oppo.market",
            "com.bbk.appstore",
            "org.fdroid.fdroid",
            "com.aurora.store",
        )
    }
}
