package com.example.ui.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {

    fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1_073_741_824L -> String.format(Locale.US, "%.2f غ.ب", bytes / 1_073_741_824.0)
            bytes >= 1_048_576L -> String.format(Locale.US, "%.1f م.ب", bytes / 1_048_576.0)
            bytes >= 1_024L -> String.format(Locale.US, "%.1f ك.ب", bytes / 1_024.0)
            else -> "$bytes بايت"
        }
    }

    fun formatTime(timestampMillis: Long): String {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.US)
        return sdf.format(Date(timestampMillis))
    }

    fun formatDateTime(timestampMillis: Long): String {
        if (timestampMillis <= 0L) return "—"
        val sdf = SimpleDateFormat("yyyy/MM/dd • HH:mm", Locale.US)
        return sdf.format(Date(timestampMillis))
    }

    fun formatNumber(value: Int): String {
        return String.format(Locale.US, "%,d", value)
    }
}
