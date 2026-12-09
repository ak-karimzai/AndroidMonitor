package com.appsentinel.work

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.appsentinel.MainActivity
import com.appsentinel.R
import com.appsentinel.data.AlertEvent
import com.appsentinel.data.Perms
import com.appsentinel.graph
import com.appsentinel.monitor.MonitorService

object Notifier {
    const val CH_MONITOR = "monitor"
    const val CH_ALERTS = "alerts"
    const val MONITOR_ID = 1

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_MONITOR, "Monitor status", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while the network or storage monitor is running"
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERTS, "Suspicious activity", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Apps using the network or your files in the background"
            },
        )
    }

    fun monitorNotification(ctx: Context, text: String): Notification {
        val stop = PendingIntent.getService(
            ctx, 1,
            Intent(ctx, MonitorService::class.java).setAction(MonitorService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(ctx, CH_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("AppSentinel is watching for background activity")
            .setContentText(text.lineSequence().firstOrNull())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(ctx, null))
            .addAction(0, "Stop", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    @SuppressLint("MissingPermission")
    fun updateMonitor(ctx: Context, text: String) {
        if (!Perms.hasNotifications(ctx)) return
        NotificationManagerCompat.from(ctx).notify(MONITOR_ID, monitorNotification(ctx, text))
    }

    /** Stores the alert in the history and shows a notification that opens the app's detail page. */
    @SuppressLint("MissingPermission")
    suspend fun alert(ctx: Context, pkg: String?, severity: Int, title: String, message: String) {
        ctx.graph.db.alerts().insert(
            AlertEvent(ts = System.currentTimeMillis(), pkg = pkg, severity = severity, title = title, message = message),
        )
        if (!Perms.hasNotifications(ctx)) return
        val n = NotificationCompat.Builder(ctx, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx, pkg))
            .build()
        NotificationManagerCompat.from(ctx).notify(title.hashCode(), n)
    }

    private fun openApp(ctx: Context, pkg: String?): PendingIntent = PendingIntent.getActivity(
        ctx,
        pkg?.hashCode() ?: 0,
        Intent(ctx, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_PKG, pkg)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
