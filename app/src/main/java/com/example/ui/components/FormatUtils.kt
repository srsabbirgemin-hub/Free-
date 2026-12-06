package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {
  fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var idx = 0
    while (value >= 1024.0 && idx < units.lastIndex) {
      value /= 1024.0
      idx++
    }
    return if (idx == 0) "${value.toLong()} B" else String.format(Locale.US, "%.1f %s", value, units[idx])
  }

  fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
      String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
      String.format(Locale.US, "%d:%02d", m, s)
    }
  }

  fun formatDate(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    return SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(timestamp))
  }

  fun copyToClipboard(context: Context, label: String, value: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
  }

  fun openUrlInBrowser(context: Context, url: String) {
    runCatching {
      val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      context.startActivity(intent)
    }.onFailure {
      Toast.makeText(context, "No browser app found to open $url", Toast.LENGTH_SHORT).show()
    }
  }

  fun openHotspotSettings(context: Context) {
    val candidates =
      listOf(
        Intent("android.settings.TETHER_SETTINGS"),
        Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"),
        Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS),
        Intent(android.provider.Settings.ACTION_SETTINGS),
      )
    for (intent in candidates) {
      val ok =
        runCatching {
          intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          context.startActivity(intent)
          true
        }.getOrDefault(false)
      if (ok) return
    }
    Toast.makeText(context, "Open Settings > Hotspot & Tethering", Toast.LENGTH_SHORT).show()
  }
}
