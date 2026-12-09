package com.appsentinel.ui

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatBytes(b: Long): String {
    val v = b.toDouble()
    return when {
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> String.format(Locale.getDefault(), "%.0f KB", v / 1024)
        b < 1024L * 1024 * 1024 -> String.format(Locale.getDefault(), "%.1f MB", v / (1024 * 1024))
        else -> String.format(Locale.getDefault(), "%.2f GB", v / (1024 * 1024 * 1024))
    }
}

/** Axis-friendly compact bytes: 0, 500 KB, 12 MB, 1.5 GB. */
fun formatBytesShort(b: Float): String {
    val v = b.toDouble()
    return when {
        v <= 0 -> "0"
        v < 1024 * 1024 -> String.format(Locale.getDefault(), "%.0f KB", v / 1024)
        v < 1024.0 * 1024 * 1024 -> String.format(Locale.getDefault(), "%.0f MB", v / (1024 * 1024))
        else -> String.format(Locale.getDefault(), "%.1f GB", v / (1024 * 1024 * 1024))
    }
}

fun formatCount(n: Number): String {
    val v = n.toLong()
    return when {
        v < 10_000 -> NumberFormat.getIntegerInstance().format(v)
        v < 1_000_000 -> String.format(Locale.getDefault(), "%.1fK", v / 1000.0)
        else -> String.format(Locale.getDefault(), "%.1fM", v / 1_000_000.0)
    }
}

fun formatAgo(ts: Long, now: Long = System.currentTimeMillis()): String {
    if (ts <= 0) return "never"
    val d = now - ts
    return when {
        d < 60_000 -> "just now"
        d < 3_600_000 -> "${d / 60_000} min ago"
        d < 86_400_000 -> "${d / 3_600_000} h ago"
        d < 30L * 86_400_000 -> "${d / 86_400_000} d ago"
        else -> SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(ts))
    }
}

fun formatClock(ts: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))

fun formatDay(ts: Long): String = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(ts))

fun formatClockSeconds(ts: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ts))
