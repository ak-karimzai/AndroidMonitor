package com.appsentinel.risk

import com.appsentinel.data.AppInfoRepository
import com.appsentinel.data.AppProfile
import com.appsentinel.data.DnsAppStats
import com.appsentinel.data.NetUsage
import com.appsentinel.ui.formatBytes

enum class RiskLevel(val label: String) { LOW("Low"), MEDIUM("Medium"), HIGH("High"), CRITICAL("Critical") }

enum class ReasonKind { NETWORK, TRACKING, PERMISSION, ACCESS, STORAGE, SOURCE }

data class RiskReason(val text: String, val points: Int, val kind: ReasonKind)

data class RiskResult(val score: Int, val level: RiskLevel, val reasons: List<RiskReason>)

enum class PermCategory { LOCATION, CAMERA, MIC, CONTACTS, SMS, CALLS, STORAGE, SENSORS, CALENDAR }

data class PermInfo(val label: String, val points: Int, val category: PermCategory)

object PermissionCatalog {
    private const val P = "android.permission."

    val map: Map<String, PermInfo> = mapOf(
        P + "ACCESS_BACKGROUND_LOCATION" to PermInfo("Location all the time", 15, PermCategory.LOCATION),
        P + "ACCESS_FINE_LOCATION" to PermInfo("Precise location", 6, PermCategory.LOCATION),
        P + "ACCESS_COARSE_LOCATION" to PermInfo("Approximate location", 3, PermCategory.LOCATION),
        P + "CAMERA" to PermInfo("Camera", 6, PermCategory.CAMERA),
        P + "RECORD_AUDIO" to PermInfo("Microphone", 8, PermCategory.MIC),
        P + "READ_CONTACTS" to PermInfo("Read contacts", 6, PermCategory.CONTACTS),
        P + "GET_ACCOUNTS" to PermInfo("See accounts on device", 3, PermCategory.CONTACTS),
        P + "READ_SMS" to PermInfo("Read SMS", 10, PermCategory.SMS),
        P + "RECEIVE_SMS" to PermInfo("Receive SMS", 8, PermCategory.SMS),
        P + "SEND_SMS" to PermInfo("Send SMS", 8, PermCategory.SMS),
        P + "RECEIVE_MMS" to PermInfo("Receive MMS", 4, PermCategory.SMS),
        P + "READ_CALL_LOG" to PermInfo("Read call log", 8, PermCategory.CALLS),
        P + "WRITE_CALL_LOG" to PermInfo("Change call log", 3, PermCategory.CALLS),
        P + "PROCESS_OUTGOING_CALLS" to PermInfo("See outgoing calls", 5, PermCategory.CALLS),
        P + "READ_PHONE_STATE" to PermInfo("Phone status and identity", 3, PermCategory.CALLS),
        P + "READ_PHONE_NUMBERS" to PermInfo("Read phone numbers", 4, PermCategory.CALLS),
        P + "CALL_PHONE" to PermInfo("Make calls", 3, PermCategory.CALLS),
        P + "ANSWER_PHONE_CALLS" to PermInfo("Answer calls", 3, PermCategory.CALLS),
        P + "READ_EXTERNAL_STORAGE" to PermInfo("Read shared storage", 5, PermCategory.STORAGE),
        P + "WRITE_EXTERNAL_STORAGE" to PermInfo("Write shared storage", 3, PermCategory.STORAGE),
        P + "READ_MEDIA_IMAGES" to PermInfo("Photos", 4, PermCategory.STORAGE),
        P + "READ_MEDIA_VIDEO" to PermInfo("Videos", 3, PermCategory.STORAGE),
        P + "READ_MEDIA_AUDIO" to PermInfo("Music and audio", 2, PermCategory.STORAGE),
        P + "READ_MEDIA_VISUAL_USER_SELECTED" to PermInfo("Selected photos", 1, PermCategory.STORAGE),
        P + "ACCESS_MEDIA_LOCATION" to PermInfo("Location stored in photos", 4, PermCategory.STORAGE),
        P + "BODY_SENSORS" to PermInfo("Body sensors", 4, PermCategory.SENSORS),
        P + "BODY_SENSORS_BACKGROUND" to PermInfo("Body sensors in background", 6, PermCategory.SENSORS),
        P + "ACTIVITY_RECOGNITION" to PermInfo("Physical activity", 3, PermCategory.SENSORS),
        P + "READ_CALENDAR" to PermInfo("Read calendar", 4, PermCategory.CALENDAR),
    )

    private val sensitive = setOf(
        P + "ACCESS_BACKGROUND_LOCATION", P + "RECORD_AUDIO", P + "CAMERA", P + "READ_SMS",
        P + "READ_CONTACTS", P + "READ_CALL_LOG", P + "READ_MEDIA_IMAGES", P + "READ_EXTERNAL_STORAGE",
    )

    fun sensitiveGranted(p: AppProfile): List<String> =
        p.granted.filter { it in sensitive }.mapNotNull { map[it]?.label }
}

/**
 * Explainable scoring: every point comes with a sentence. The score says "worth reviewing", not
 * "malware": Android does not let one app see inside another, so this is behaviour + capability.
 */
object RiskEngine {
    private const val MB = 1024L * 1024L

    fun evaluate(
        p: AppProfile,
        net: NetUsage,
        windowLabel: String,
        usedInWindow: Boolean,
        dns: DnsAppStats?,
        filesCreated: Int,
    ): RiskResult {
        val reasons = mutableListOf<RiskReason>()
        fun add(points: Int, kind: ReasonKind, text: String) {
            if (points > 0) reasons += RiskReason(text, points, kind)
        }

        // --- network behaviour (NetworkStatsManager) ---
        val bg = net.bg
        when {
            bg >= 200 * MB -> add(25, ReasonKind.NETWORK, "Transferred ${formatBytes(bg)} in the background in the last $windowLabel")
            bg >= 50 * MB -> add(18, ReasonKind.NETWORK, "Transferred ${formatBytes(bg)} in the background in the last $windowLabel")
            bg >= 10 * MB -> add(10, ReasonKind.NETWORK, "Transferred ${formatBytes(bg)} in the background in the last $windowLabel")
            bg >= 2 * MB -> add(5, ReasonKind.NETWORK, "Transferred ${formatBytes(bg)} in the background in the last $windowLabel")
        }
        if (net.total > MB && bg.toDouble() / net.total > 0.7) {
            add(8, ReasonKind.NETWORK, "${(bg * 100 / net.total)}% of its traffic happens while you're not using it")
        }
        if (!usedInWindow && bg > MB) {
            add(15, ReasonKind.NETWORK, "Used the network although you didn't open it in the last $windowLabel")
        }
        if (bg > 5 * MB && net.bgTx > net.bgRx && net.bgTx > 2 * MB) {
            add(8, ReasonKind.NETWORK, "Uploads more than it downloads in the background (${formatBytes(net.bgTx)} sent)")
        }

        // --- DNS monitor observations ---
        if (dns != null) {
            when {
                dns.bg >= 100 -> add(10, ReasonKind.NETWORK, "${dns.bg} server lookups while in the background")
                dns.bg >= 20 -> add(5, ReasonKind.NETWORK, "${dns.bg} server lookups while in the background")
            }
            if (dns.screenOff >= 30) add(8, ReasonKind.NETWORK, "${dns.screenOff} lookups while your screen was off")
            if (dns.trackers > 0) {
                add(
                    minOf(15, 4 + dns.trackers * 3), ReasonKind.TRACKING,
                    "Talks to ${dns.trackers} advertising/analytics compan${if (dns.trackers == 1) "y" else "ies"} (${dns.trackerHits} lookups)",
                )
            }
        }

        // --- permissions (capped so a feature-rich app is not automatically "critical") ---
        val perms = p.granted.mapNotNull { PermissionCatalog.map[it] }.sortedByDescending { it.points }
        var permPoints = 0
        for (pi in perms) {
            val pts = minOf(pi.points, 30 - permPoints)
            if (pts <= 0) break
            permPoints += pts
            add(pts, ReasonKind.PERMISSION, "Permission: ${pi.label}")
        }

        // --- power over other apps ---
        p.special.forEach { add(it.points, ReasonKind.ACCESS, "${it.title}: ${it.explain}") }

        // --- install source ---
        if (!p.isSystem && p.installer !in AppInfoRepository.TRUSTED_STORES) {
            add(10, ReasonKind.SOURCE, "Installed from outside an app store (${p.installer ?: "unknown source"})")
        }

        // --- combinations ---
        val sensitive = PermissionCatalog.sensitiveGranted(p)
        if (sensitive.isNotEmpty() && bg > 5 * MB) {
            add(10, ReasonKind.NETWORK, "Can access ${sensitive.take(3).joinToString().lowercase()} and sends data in the background")
        }
        if (p.startsAtBoot && bg > MB) add(3, ReasonKind.NETWORK, "Starts itself automatically after every reboot")
        if (filesCreated >= 50) add(3, ReasonKind.STORAGE, "Created $filesCreated files in shared storage")

        var score = reasons.sumOf { it.points }.coerceAtMost(100)
        if (p.isSystem) score = score * 6 / 10 // system components legitimately do more in the background
        val level = when {
            score >= 70 -> RiskLevel.CRITICAL
            score >= 45 -> RiskLevel.HIGH
            score >= 20 -> RiskLevel.MEDIUM
            else -> RiskLevel.LOW
        }
        return RiskResult(score, level, reasons.sortedByDescending { it.points })
    }
}
