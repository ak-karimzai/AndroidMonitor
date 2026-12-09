package com.appsentinel.work

import android.content.Context
import android.os.Process
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.appsentinel.data.Perms
import com.appsentinel.data.SpecialAccess
import com.appsentinel.graph
import com.appsentinel.ui.formatBytes
import java.util.concurrent.TimeUnit

/**
 * Runs every 30 minutes even when the monitors are off:
 *  - alerts when an app moved a lot of data in the background while you never opened it,
 *  - alerts when an app newly gained power over other apps (accessibility, notification access...),
 *  - prunes old history.
 */
class BackgroundScanWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val g = ctx.graph
        val now = System.currentTimeMillis()

        if (Perms.hasUsageAccess(ctx)) {
            val last = g.prefs.lastScanTs.takeIf { it > 0 && now - it < 6 * HOUR } ?: (now - HOUR)
            val net = g.netStats.perUid(last, now)
            val sessions = g.usage.sessions(last, now)
            val threshold = g.prefs.settings.value.bgAlertThresholdMb * 1024L * 1024L
            for ((uid, usage) in net) {
                if (uid < Process.FIRST_APPLICATION_UID || uid == Process.myUid()) continue
                if (usage.bg < threshold) continue
                val pkgs = g.apps.packagesForUid(uid)
                val pkg = pkgs.firstOrNull() ?: continue
                if (g.apps.isSystem(pkg)) continue
                val opened = pkgs.any { !sessions[it].isNullOrEmpty() }
                if (opened) continue
                Notifier.alert(
                    ctx, pkg, 2,
                    "${g.apps.label(pkg)} used ${formatBytes(usage.bg)} in the background",
                    "You didn't open it since ${android.text.format.DateFormat.getTimeFormat(ctx).format(last)}. " +
                        "Uploaded ${formatBytes(usage.bgTx)}, downloaded ${formatBytes(usage.bgRx)}.",
                )
            }
        }

        val watched = setOf(
            SpecialAccess.ACCESSIBILITY, SpecialAccess.NOTIFICATION_LISTENER, SpecialAccess.DEVICE_ADMIN,
            SpecialAccess.USAGE_ACCESS, SpecialAccess.ALL_FILES, SpecialAccess.OVERLAY, SpecialAccess.INSTALL_PACKAGES,
        )
        val profiles = g.apps.loadProfiles(force = true)
        val current = profiles.flatMap { p -> p.special.filter { it in watched }.map { "${p.pkg}|${it.name}" } }.toSet()
        val known = g.prefs.knownAccess
        if (known != null) {
            for (entry in current - known) {
                val (pkg, access) = entry.split('|')
                val a = SpecialAccess.valueOf(access)
                Notifier.alert(ctx, pkg, 3, "${g.apps.label(pkg)} now has ${a.title.lowercase()}", a.explain)
            }
        }
        g.prefs.knownAccess = current

        val keep = now - 7 * DAY
        g.db.dns().prune(keep)
        g.db.files().prune(keep)
        g.db.alerts().prune(now - 30 * DAY)
        g.prefs.lastScanTs = now
        return Result.success()
    }

    companion object {
        private const val HOUR = 60 * 60_000L
        private const val DAY = 24 * HOUR

        fun schedule(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "background-scan",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<BackgroundScanWorker>(30, TimeUnit.MINUTES).build(),
            )
        }
    }
}
