package com.appsentinel.data

import com.appsentinel.risk.RiskResult

/** Capabilities that let an app watch, read or control other apps. */
enum class SpecialAccess(val title: String, val explain: String, val points: Int) {
    ACCESSIBILITY(
        "Accessibility service",
        "Can read everything shown on screen in every app, and can tap and type for you.",
        25,
    ),
    NOTIFICATION_LISTENER(
        "Notification access",
        "Reads the notifications of all other apps, including messages and login codes.",
        15,
    ),
    DEVICE_ADMIN(
        "Device admin",
        "Can lock or wipe the device and is harder to uninstall.",
        15,
    ),
    ALL_FILES(
        "All files access",
        "Can read and change other apps' files in shared storage (Download, Documents, DCIM...).",
        15,
    ),
    USAGE_ACCESS(
        "Usage access",
        "Sees which apps you use, when, and for how long.",
        10,
    ),
    OVERLAY(
        "Display over other apps",
        "Can draw on top of other apps, a technique used by fake login screens.",
        8,
    ),
    INSTALL_PACKAGES(
        "Install unknown apps",
        "Can download and install other apps.",
        8,
    ),
    VPN_PROVIDER(
        "VPN provider",
        "Can route all of the device's traffic through itself once enabled.",
        5,
    ),
    QUERY_ALL_PACKAGES(
        "Sees all installed apps",
        "Can list every app you have installed (used for fingerprinting and profiling).",
        4,
    ),
}

data class AppProfile(
    val pkg: String,
    val label: String,
    val uid: Int,
    val isSystem: Boolean,
    val installer: String?,
    val firstInstall: Long,
    val lastUpdate: Long,
    val targetSdk: Int,
    val requested: Set<String>,
    val granted: Set<String>,
    val special: Set<SpecialAccess>,
    val startsAtBoot: Boolean,
)

data class NetUsage(
    val fgRx: Long = 0,
    val fgTx: Long = 0,
    val bgRx: Long = 0,
    val bgTx: Long = 0,
    val wifi: Long = 0,
    val mobile: Long = 0,
) {
    val fg: Long get() = fgRx + fgTx
    val bg: Long get() = bgRx + bgTx
    val total: Long get() = fg + bg
    val upload: Long get() = fgTx + bgTx

    operator fun plus(o: NetUsage) = NetUsage(
        fgRx + o.fgRx, fgTx + o.fgTx, bgRx + o.bgRx, bgTx + o.bgTx, wifi + o.wifi, mobile + o.mobile,
    )
}

data class TimeBucket(val start: Long, val end: Long, val fg: Long, val bg: Long)

data class AppReport(
    val profile: AppProfile,
    val net: NetUsage,
    val lastUsed: Long,
    val usedInWindow: Boolean,
    val dns: DnsAppStats?,
    val filesCreated: Int,
    val risk: RiskResult,
)
