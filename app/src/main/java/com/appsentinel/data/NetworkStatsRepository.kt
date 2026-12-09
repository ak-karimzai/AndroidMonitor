package com.appsentinel.data

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager

/**
 * Per-app traffic from the system's own accounting (NetworkStatsManager).
 * Android records every UID's bytes split into foreground and background state, so this works
 * without root and without a VPN, but only at the system's ~2 hour bucket resolution.
 */
@Suppress("DEPRECATION") // TYPE_WIFI / TYPE_MOBILE are still the NetworkStatsManager API.
class NetworkStatsRepository(context: Context) {
    private val nsm = context.getSystemService(NetworkStatsManager::class.java)
    private val types = intArrayOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)

    fun perUid(start: Long, end: Long): Map<Int, NetUsage> {
        val out = HashMap<Int, NetUsage>()
        for (type in types) {
            val stats = runCatching { nsm.querySummary(type, null, start, end) }.getOrNull() ?: continue
            val b = NetworkStats.Bucket()
            try {
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(b)
                    val fg = b.state == NetworkStats.Bucket.STATE_FOREGROUND
                    val bytes = b.rxBytes + b.txBytes
                    val u = NetUsage(
                        fgRx = if (fg) b.rxBytes else 0,
                        fgTx = if (fg) b.txBytes else 0,
                        bgRx = if (fg) 0 else b.rxBytes,
                        bgTx = if (fg) 0 else b.txBytes,
                        wifi = if (type == ConnectivityManager.TYPE_WIFI) bytes else 0,
                        mobile = if (type == ConnectivityManager.TYPE_MOBILE) bytes else 0,
                    )
                    out[b.uid] = out[b.uid]?.plus(u) ?: u
                }
            } finally {
                stats.close()
            }
        }
        return out
    }

    /** Device-wide foreground/background bytes in [bins] equal windows. */
    fun deviceSeries(start: Long, end: Long, bins: Int, excludeUid: Int): List<TimeBucket> {
        val step = (end - start) / bins
        return (0 until bins).map { i ->
            val s = start + i * step
            val e = if (i == bins - 1) end else s + step
            val m = perUid(s, e)
            var fg = 0L
            var bg = 0L
            m.forEach { (uid, u) ->
                if (uid != excludeUid) {
                    fg += u.fg
                    bg += u.bg
                }
            }
            TimeBucket(s, e, fg, bg)
        }
    }

    /** One app's foreground/background bytes in [bins] equal windows. */
    fun uidSeries(uid: Int, start: Long, end: Long, bins: Int): List<TimeBucket> {
        val step = (end - start) / bins
        val fg = LongArray(bins)
        val bg = LongArray(bins)
        val states = intArrayOf(NetworkStats.Bucket.STATE_FOREGROUND, NetworkStats.Bucket.STATE_DEFAULT)
        for (type in types) for (state in states) {
            val stats = runCatching {
                nsm.queryDetailsForUidTagState(type, null, start, end, uid, NetworkStats.Bucket.TAG_NONE, state)
            }.getOrNull() ?: continue
            val b = NetworkStats.Bucket()
            try {
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(b)
                    val mid = (b.startTimeStamp + b.endTimeStamp) / 2
                    val idx = ((mid - start) / step).toInt().coerceIn(0, bins - 1)
                    val bytes = b.rxBytes + b.txBytes
                    if (state == NetworkStats.Bucket.STATE_FOREGROUND) fg[idx] += bytes else bg[idx] += bytes
                }
            } finally {
                stats.close()
            }
        }
        return (0 until bins).map { i ->
            val s = start + i * step
            TimeBucket(s, if (i == bins - 1) end else s + step, fg[i], bg[i])
        }
    }
}
