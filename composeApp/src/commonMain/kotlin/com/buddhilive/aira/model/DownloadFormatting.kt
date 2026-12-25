package com.buddhilive.aira.model

import kotlin.math.roundToInt

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> "${formatOneDecimal(bytes / gb)} GB"
        bytes >= mb -> "${formatOneDecimal(bytes / mb)} MB"
        bytes >= kb -> "${formatOneDecimal(bytes / kb)} KB"
        else -> "$bytes B"
    }
}

fun formatSpeed(bytesPerSecond: Double): String {
    if (bytesPerSecond <= 0.0) return "—"
    return "${formatBytes(bytesPerSecond.toLong())}/s"
}

fun formatEta(seconds: Long?): String {
    if (seconds == null || seconds < 0L) return "Calculating…"
    val hours = seconds / 3600L
    val minutes = (seconds % 3600L) / 60L
    val secs = seconds % 60L
    return when {
        hours > 0L -> "${hours}h ${minutes.toString().padStart(2, '0')}m"
        minutes > 0L -> "${minutes}m ${secs.toString().padStart(2, '0')}s"
        else -> "${secs}s"
    }
}

fun formatDuration(seconds: Double?): String {
    if (seconds == null || seconds < 0.0) return "Audio"
    val total = seconds.roundToInt().coerceAtLeast(0)
    val mins = total / 60
    val secs = total % 60
    return if (mins > 0) {
        "${mins}:${secs.toString().padStart(2, '0')}"
    } else {
        "0:${secs.toString().padStart(2, '0')}"
    }
}

private fun formatOneDecimal(value: Double): String {
    val rounded = (value * 10.0).roundToInt() / 10.0
    val whole = rounded.toLong()
    val tenths = ((rounded - whole) * 10.0).roundToInt().coerceIn(0, 9)
    return "$whole.$tenths"
}
