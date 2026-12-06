package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.network.NetworkStatus
import com.example.network.QrCodeGenerator
import com.example.ui.MainUiState
import com.example.ui.components.FormatUtils

@Composable
fun NetworkScreen(
  uiState: MainUiState,
  onSaveCustomHostName: (String) -> Unit,
  onSaveHotspotSsid: (String) -> Unit,
) {
  val context = LocalContext.current
  val net = uiState.network
  val isLive = net.status == NetworkStatus.LIVE
  var qrTab by remember { mutableIntStateOf(0) }
  var hostInput by remember(uiState.security.customHostName) {
    mutableStateOf(uiState.security.customHostName)
  }
  var ssidInput by remember(uiState.security.hotspotSsid) {
    mutableStateOf(uiState.security.hotspotSsid)
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("Quick Share QR Codes", style = MaterialTheme.typography.titleLarge)
          }

          if (!isLive) {
            Text(
              text = "Start the wireless network on the Dashboard tab to generate live Wi-Fi & Website QR codes.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              FilterChip(
                selected = qrTab == 0,
                onClick = { qrTab = 0 },
                label = { Text("1. Viewer QR") },
                modifier = Modifier.testTag("qr_tab_website"),
              )
              FilterChip(
                selected = qrTab == 2,
                onClick = { qrTab = 2 },
                label = { Text("2. Admin QR") },
                modifier = Modifier.testTag("qr_tab_admin"),
              )
              if (!net.wifiQrPayload.isNullOrBlank()) {
                FilterChip(
                  selected = qrTab == 1,
                  onClick = { qrTab = 1 },
                  label = { Text("3. Wi-Fi QR") },
                  modifier = Modifier.testTag("qr_tab_wifi"),
                )
              }
            }

            val payload =
              when {
                qrTab == 1 && !net.wifiQrPayload.isNullOrBlank() -> net.wifiQrPayload!!
                qrTab == 2 -> net.adminUrl.orEmpty()
                else -> net.primaryUrl.orEmpty()
              }
            val qrBitmap = remember(payload) { QrCodeGenerator.generate(payload, 520) }

            qrBitmap?.let { bmp ->
              Surface(
                color = Color.White,
                shape = RoundedCornerShape(16.dp),
              ) {
                Image(
                  bitmap = bmp.asImageBitmap(),
                  contentDescription =
                    when (qrTab) {
                      1 -> "Wi-Fi Join QR Code"
                      2 -> "Admin Panel QR Code"
                      else -> "Website URL QR Code"
                    },
                  modifier = Modifier.padding(14.dp).size(220.dp),
                )
              }
            }

            if (qrTab == 1 && !net.ssid.isNullOrBlank()) {
              val securityNote =
                if (net.passphrase.isNullOrBlank()) "No Password (Open Wi-Fi)"
                else "Password protected"
              Text(
                text = "Scan once with camera to join & auto-reconnect: ${net.ssid} · $securityNote",
                style = MaterialTheme.typography.bodyMedium,
              )
            } else {
              val url = if (qrTab == 2) net.adminUrl.orEmpty() else net.primaryUrl.orEmpty()
              Text(url, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
              Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                  onClick = { FormatUtils.copyToClipboard(context, "Portal URL", url) },
                  modifier = Modifier.testTag("network_copy_url_button"),
                ) {
                  Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Copy URL")
                }
                OutlinedButton(
                  onClick = { FormatUtils.openUrlInBrowser(context, url) },
                  modifier = Modifier.testTag("network_open_browser_button"),
                ) {
                  Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Open Browser")
                }
              }
            }
          }
        }
      }
    }

    // Custom .srs Link Card
    item {
      val sanitizedPreview =
        com.example.security.SecurityManager.sanitizeHostLabel(hostInput).ifBlank {
          uiState.security.customHostName
        }
      val previewSrsUrl = "http://$sanitizedPreview.srs"
      val previewSrsAdminUrl = "http://$sanitizedPreview.srs/admin.html"
      val previewMdnsUrl = "http://$sanitizedPreview.local:${net.port}"

      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("Customize Portal Link (http://<name>.srs)", style = MaterialTheme.typography.titleMedium)
          }
          Text(
            text =
              "Set any name after http:// (letters, numbers, hyphen). The domain always ends with .srs and updates mDNS (.local) immediately.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
              value = hostInput,
              onValueChange = { hostInput = it },
              label = { Text("Custom Name (e.g. abcd)") },
              prefix = { Text("http://") },
              suffix = { Text(".srs") },
              singleLine = true,
              modifier = Modifier.weight(1f).testTag("custom_hostname_input"),
            )
            Button(
              onClick = { onSaveCustomHostName(hostInput) },
              enabled = com.example.security.SecurityManager.sanitizeHostLabel(hostInput).length >= 2,
              modifier = Modifier.testTag("save_hostname_button"),
            ) {
              Text("Save")
            }
          }
          uiState.auth.authError?.let { err ->
            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
          uiState.auth.statusMessage?.let { msg ->
            Text(msg, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
          }

          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = "• Custom .srs Viewer: $previewSrsUrl",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
              )
              Text(
                text = "• Custom .srs Admin: $previewSrsAdminUrl",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
              )
              Text(
                text = "• Auto mDNS (No Root): $previewMdnsUrl",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                  onClick = { FormatUtils.copyToClipboard(context, "Custom .srs URL", previewSrsUrl) },
                  modifier = Modifier.testTag("copy_custom_srs_button"),
                ) {
                  Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Copy .srs Link")
                }
                OutlinedButton(
                  onClick = { FormatUtils.copyToClipboard(context, "mDNS Link", previewMdnsUrl) },
                  modifier = Modifier.testTag("copy_mdns_url_button"),
                ) {
                  Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Copy .local")
                }
              }
            }
          }
        }
      }
    }

    // Open Wi-Fi Hotspot (No Password) Card
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("Open Wi-Fi Hotspot (No Password)", style = MaterialTheme.typography.titleMedium)
          }
          Text(
            text =
              "Edit your preferred Open Wi-Fi name below. When Portable Hotspot Security is set to None (No Password), viewers who connect once will auto-connect whenever their Wi-Fi is ON.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
              value = ssidInput,
              onValueChange = { ssidInput = it },
              label = { Text("Wi-Fi Name (SSID)") },
              singleLine = true,
              modifier = Modifier.weight(1f).testTag("hotspot_ssid_input"),
            )
            Button(
              onClick = { onSaveHotspotSsid(ssidInput) },
              enabled = com.example.security.SecurityManager.sanitizeWifiSsid(ssidInput).isNotBlank(),
              modifier = Modifier.testTag("save_ssid_button"),
            ) {
              Text("Save")
            }
          }
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
              onClick = { FormatUtils.copyToClipboard(context, "Wi-Fi Name", uiState.security.hotspotSsid) },
              modifier = Modifier.testTag("copy_ssid_button"),
            ) {
              Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Copy Wi-Fi Name")
            }
            OutlinedButton(
              onClick = { FormatUtils.openHotspotSettings(context) },
              modifier = Modifier.testTag("network_hotspot_settings_button"),
            ) {
              Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Hotspot Settings")
            }
          }
        }
      }
    }

    // Separate Admin Console URL Card
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("Separate Web Admin Panel (/admin.html)", style = MaterialTheme.typography.titleMedium)
          }
          Text(
            text =
              "Viewer site (index.html) and Admin Console (admin.html) are completely separate. Open /admin.html from any browser to upload videos, photos, apps (APK/ZIP), or manage devices.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          val adminUrl = net.adminUrl ?: "Start network to get live /admin.html URL"
          Text(
            text = "Direct Admin URL: $adminUrl",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
          Text(
            text = "Custom Admin URL: ${net.customSrsAdminUrl}  |  mDNS: http://${uiState.security.customHostName}.local:${net.port}/admin.html",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (isLive && !net.adminUrl.isNullOrBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              OutlinedButton(
                onClick = { FormatUtils.copyToClipboard(context, "Admin URL", net.adminUrl!!) },
                modifier = Modifier.testTag("copy_admin_url_button"),
              ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy Admin Link")
              }
              OutlinedButton(
                onClick = { FormatUtils.openUrlInBrowser(context, net.adminUrl!!) },
                modifier = Modifier.testTag("open_admin_browser_button"),
              ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open Admin")
              }
            }
          }
        }
      }
    }

    // Local DNS & Captive Portal status
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Router, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("Local Name Resolution & Portal", style = MaterialTheme.typography.titleMedium)
          }
          Text(
            text = "• Direct Viewer URL: ${net.primaryUrl ?: "Inactive"}",
            style = MaterialTheme.typography.bodyMedium,
          )
          Text(
            text = "• Direct Admin URL: ${net.adminUrl ?: "Inactive"}",
            style = MaterialTheme.typography.bodyMedium,
          )
          Text(
            text = "• Custom .srs Target: ${net.customSrsUrl} (and /admin.html)",
            style = MaterialTheme.typography.bodyMedium,
          )
          Text(
            text =
              "• mDNS Discovery (NsdManager + UDP 5353): ${
                if (isLive && net.mdnsActive) "Active (http://${net.customHostLabel}.local:${net.port})" else "Standby"
              }",
            style = MaterialTheme.typography.bodyMedium,
          )
          Text(
            text = "• Local *.srs DNS Responder: ${if (isLive) net.dnsStatus.note else "Standby"}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text =
              "• Captive Portal Probe Routes: /generate_204, /hotspot-detect.html, /connecttest.txt active while LIVE.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    // Honest Android OS Networking Limitations
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.width(8.dp))
            Text("Android Network Capabilities & Limits", style = MaterialTheme.typography.titleMedium)
          }
          LimitationBullet(
            title = "1. Unprivileged Port (8080 vs 80)",
            body = "Without root, Android blocks binding ports below 1024. StreamBox uses port 8080 (e.g. http://192.168.43.1:8080 and /admin.html).",
          )
          LimitationBullet(
            title = "2. Local-Only Hotspot & Internet",
            body = "Android's LocalOnlyHotspot shares no mobile data by design and assigns a system SSID/password. Some OEMs disable it if Portable Hotspot is already on—use Wi-Fi Direct or Current Wi-Fi LAN in that case.",
          )
          LimitationBullet(
            title = "3. DNS (.local vs custom *.srs)",
            body = "Unrooted apps cannot hijack system DNS port 53 to force arbitrary TLDs like *.srs on every client phone. StreamBox resolves /admin.html for any hostname/IP reaching the phone, registers mDNS (<name>.local:8080/admin.html), and always provides QR Code + direct IP URLs.",
          )
          LimitationBullet(
            title = "4. Captive Portal & Client Isolation",
            body = "Android's system DHCP server controls Captive Portal auto-popup. On public routers with Client Isolation enabled, direct phone-to-phone connections are blocked by the router; use Local-Only Hotspot or Wi-Fi Direct instead.",
          )
        }
      }
    }
  }
}

@Composable
private fun LimitationBullet(title: String, body: String) {
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}
