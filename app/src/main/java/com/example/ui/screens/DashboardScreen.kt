package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.network.NetworkMode
import com.example.network.NetworkStatus
import com.example.network.QrCodeGenerator
import com.example.ui.MainUiState
import com.example.ui.components.FormatUtils
import com.example.ui.theme.LiveEmerald

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
  uiState: MainUiState,
  onSelectMode: (NetworkMode) -> Unit,
  onStartNetwork: (NetworkMode) -> Unit,
  onStopNetwork: () -> Unit,
  onToggleClientBlock: (String, Boolean) -> Unit,
  onToggleRequestResolved: (Long, Boolean) -> Unit,
  onDeleteRequest: (Long) -> Unit,
  onSaveCustomHostName: (String) -> Unit,
  onSaveHotspotSsid: (String) -> Unit,
  onOpenQrTab: () -> Unit,
  onOpenVideosTab: () -> Unit,
) {
  val context = LocalContext.current
  val net = uiState.network
  val isLive = net.status == NetworkStatus.LIVE
  val isStarting = net.status == NetworkStatus.STARTING
  var showHostDialog by remember { mutableStateOf(false) }
  var showWifiDialog by remember { mutableStateOf(false) }
  var pendingPermissionMode by remember { mutableStateOf(net.mode) }

  val permissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
      onStartNetwork(pendingPermissionMode)
    }

  fun launchNetworkWithPermissions(targetMode: NetworkMode) {
    pendingPermissionMode = targetMode
    val needed = mutableListOf<String>()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      if (
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
      ) {
        needed += Manifest.permission.POST_NOTIFICATIONS
      }
      if (
        targetMode != NetworkMode.EXISTING_WIFI_LAN &&
          ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) !=
            PackageManager.PERMISSION_GRANTED
      ) {
        needed += Manifest.permission.NEARBY_WIFI_DEVICES
      }
    } else if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
        targetMode != NetworkMode.EXISTING_WIFI_LAN &&
        targetMode != NetworkMode.OPEN_PORTABLE_HOTSPOT &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) !=
          PackageManager.PERMISSION_GRANTED
    ) {
      needed += Manifest.permission.ACCESS_FINE_LOCATION
    }

    if (needed.isEmpty()) {
      onStartNetwork(targetMode)
    } else {
      permissionLauncher.launch(needed.toTypedArray())
    }
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    // Hero Broadcast Card
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border =
          BorderStroke(
            width = 1.dp,
            color =
              if (isLive) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
              else MaterialTheme.colorScheme.outline,
          ),
      ) {
        Column {
          Box(modifier = Modifier.fillMaxWidth().height(126.dp)) {
            Image(
              painter = painterResource(id = R.drawable.img_hero_network),
              contentDescription = "Wireless broadcast signal header",
              modifier = Modifier.fillMaxSize(),
              contentScale = ContentScale.Crop,
            )
            Box(
              modifier =
                Modifier.fillMaxSize()
                  .background(
                    Brush.verticalGradient(
                      listOf(
                        Color.Black.copy(alpha = 0.25f),
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                      )
                    )
                  )
            )
            Row(
              modifier = Modifier.fillMaxWidth().align(Alignment.BottomStart).padding(16.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column {
                Text(text = "Offline Video Broadcast", style = MaterialTheme.typography.titleLarge)
                Text(
                  text = net.mode.label,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              StatusPill(status = net.status)
            }
          }

          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            if (!isLive && !isStarting) {
              Text(
                text = "Select Wireless Mode",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                NetworkMode.entries.forEach { mode ->
                  FilterChip(
                    selected = net.mode == mode,
                    onClick = { onSelectMode(mode) },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("mode_chip_${mode.name.lowercase()}"),
                  )
                }
              }
              Text(
                text = net.mode.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }

            if (!net.errorMessage.isNullOrBlank()) {
              Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(
                  modifier = Modifier.padding(12.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Text(
                    text = net.errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                  )
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (net.needsHotspotSettingsAction) {
                      Button(
                        onClick = { FormatUtils.openHotspotSettings(context) },
                        modifier = Modifier.testTag("open_hotspot_settings_button"),
                      ) {
                        Text("Open Hotspot Settings")
                      }
                    }
                    net.fallbackMode?.let { fallback ->
                      OutlinedButton(
                        onClick = {
                          onSelectMode(fallback)
                          launchNetworkWithPermissions(fallback)
                        },
                        modifier = Modifier.testTag("fallback_mode_button"),
                      ) {
                        Text("Try ${fallback.label}")
                      }
                    }
                  }
                }
              }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              if (isLive || isStarting) {
                Button(
                  onClick = onStopNetwork,
                  colors =
                    ButtonDefaults.buttonColors(
                      containerColor = MaterialTheme.colorScheme.tertiary,
                      contentColor = Color.White,
                    ),
                  modifier = Modifier.weight(1f).height(50.dp).testTag("stop_network_button"),
                ) {
                  Icon(Icons.Filled.Stop, contentDescription = null)
                  Spacer(Modifier.width(8.dp))
                  Text("Stop Network")
                }
              } else {
                Button(
                  onClick = { launchNetworkWithPermissions(net.mode) },
                  modifier = Modifier.weight(1f).height(50.dp).testTag("start_network_button"),
                ) {
                  Icon(Icons.Filled.PlayArrow, contentDescription = null)
                  Spacer(Modifier.width(8.dp))
                  Text("Start Network")
                }
              }
            }

            Surface(
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Row(
                  modifier = Modifier.weight(1f),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(
                    Icons.Filled.Language,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                  )
                  Column {
                    Text(
                      text = "Custom Link: ${net.customSrsUrl}",
                      style = MaterialTheme.typography.labelLarge,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = "mDNS: http://${net.customHostLabel}.local:${net.port}",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
                OutlinedButton(
                  onClick = { showHostDialog = true },
                  modifier = Modifier.testTag("dashboard_edit_srs_button"),
                ) {
                  Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Change")
                }
              }
            }
            Surface(
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Row(
                  modifier = Modifier.weight(1f),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(
                    Icons.Filled.Wifi,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                  )
                  Column {
                    Text(
                      text = "Wi-Fi Name: ${uiState.security.hotspotSsid}",
                      style = MaterialTheme.typography.labelLarge,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = "No Password (Open) • Auto-connect if viewer Wi-Fi is ON",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
                OutlinedButton(
                  onClick = { showWifiDialog = true },
                  modifier = Modifier.testTag("dashboard_edit_wifi_button"),
                ) {
                  Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Edit")
                }
              }
            }
            uiState.auth.statusMessage?.let { msg ->
              Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }
          }
        }
      }
    }

    // Live Connection Info + Quick QR
    if (isLive) {
      item {
        val url = net.primaryUrl.orEmpty()
        val qrBitmap = remember(url) { QrCodeGenerator.generate(url, 320) }
        Card(
          modifier = Modifier.fillMaxWidth(),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("Guest Browser Link", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                  text = url,
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                )
                Text(
                  text = "Custom .srs: ${net.customSrsUrl}  (Admin: /admin.html)",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                net.mdnsUrl?.let { mdns ->
                  Text(
                    text = "Local mDNS (No Root): $mdns",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              qrBitmap?.let { bmp ->
                Surface(
                  color = Color.White,
                  shape = RoundedCornerShape(10.dp),
                  onClick = onOpenQrTab,
                  modifier = Modifier.size(74.dp).testTag("quick_qr_button"),
                ) {
                  Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Scan QR code to open website",
                    modifier = Modifier.padding(4.dp).fillMaxSize(),
                  )
                }
              }
            }

            if (!net.ssid.isNullOrBlank()) {
              Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(
                  modifier = Modifier.padding(12.dp),
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  CopyInfoRow(label = "Wi-Fi Name (SSID)", value = net.ssid) {
                    FormatUtils.copyToClipboard(context, "Wi-Fi Name", net.ssid)
                  }
                  if (!net.passphrase.isNullOrBlank()) {
                    CopyInfoRow(label = "Password", value = net.passphrase) {
                      FormatUtils.copyToClipboard(context, "Wi-Fi Password", net.passphrase)
                    }
                  } else if (net.isOpenHotspot) {
                    Text(
                      text = "Password: None (Open Wi-Fi • Viewers auto-connect once saved)",
                      style = MaterialTheme.typography.labelMedium,
                      color = LiveEmerald,
                    )
                  }
                }
              }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = { FormatUtils.copyToClipboard(context, "Website URL", url) },
                modifier = Modifier.weight(1f).testTag("copy_url_button"),
              ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy Link")
              }
              OutlinedButton(
                onClick = { FormatUtils.openUrlInBrowser(context, url) },
                modifier = Modifier.weight(1f).testTag("open_browser_button"),
              ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Preview Web")
              }
              IconButton(
                onClick = onOpenQrTab,
                modifier = Modifier.testTag("open_full_qr_button"),
              ) {
                Icon(Icons.Filled.QrCode2, contentDescription = "Show Full QR Codes")
              }
            }
          }
        }
      }
    }

    // Quick Stats Row + Live Bandwidth
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        StatCard(
          title = "Total Videos",
          value = "${uiState.storageStats.videoCount}",
          icon = Icons.Filled.VideoLibrary,
          onClick = onOpenVideosTab,
          modifier = Modifier.weight(1f),
        )
        StatCard(
          title = "Connected",
          value = "${uiState.connectedDevices.size}",
          icon = Icons.Filled.Devices,
          onClick = onOpenQrTab,
          modifier = Modifier.weight(1f),
        )
        StatCard(
          title = "Shared Data",
          value = FormatUtils.formatBytes(uiState.trafficStats.totalBytesServed),
          icon = Icons.Filled.Speed,
          onClick = onOpenQrTab,
          modifier = Modifier.weight(1f),
        )
      }
    }

    // Storage Usage Card
    item {
      val stats = uiState.storageStats
      val usedRatio =
        if (stats.totalDeviceBytes > 0L) {
          ((stats.totalDeviceBytes - stats.freeDeviceBytes).toFloat() /
              stats.totalDeviceBytes.toFloat())
            .coerceIn(0f, 1f)
        } else 0f
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                Icons.Filled.Storage,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
              Spacer(Modifier.width(8.dp))
              Text("Storage & Traffic", style = MaterialTheme.typography.titleMedium)
            }
            Text(
              text = "${uiState.trafficStats.activeStreams} active streams",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          LinearProgressIndicator(
            progress = { usedRatio },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
          )
          Text(
            text =
              "${FormatUtils.formatBytes(stats.usedByVideosBytes)} videos · ${FormatUtils.formatBytes(stats.freeDeviceBytes)} free",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    // Connected Devices Header + Block/Unblock
    item {
      Text(
        text = "Live Connected Devices (${uiState.connectedDevices.size})",
        style = MaterialTheme.typography.titleMedium,
      )
    }

    if (uiState.connectedDevices.isEmpty()) {
      item {
        Card(
          modifier = Modifier.fillMaxWidth(),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
          Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              Icons.Filled.WifiTethering,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
            Text(
              text =
                if (isLive) {
                  "Waiting for phones to join and open ${net.primaryUrl ?: "the portal"}."
                } else {
                  "Start the wireless network above to let nearby phones stream videos."
                },
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    } else {
      items(uiState.connectedDevices, key = { it.ipAddress }) { dev ->
        Card(
          modifier = Modifier.fillMaxWidth(),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(dev.deviceLabel, style = MaterialTheme.typography.titleMedium)
              Text(
                text =
                  "${dev.ipAddress} · ${FormatUtils.formatBytes(dev.bytesStreamed)} · ${dev.requestCount} reqs",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            OutlinedButton(
              onClick = { onToggleClientBlock(dev.ipAddress, !dev.isBlocked) },
              modifier = Modifier.testTag("block_client_button_${dev.ipAddress}"),
            ) {
              Icon(
                Icons.Filled.Block,
                contentDescription = null,
                tint =
                  if (dev.isBlocked) MaterialTheme.colorScheme.error
                  else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(4.dp))
              Text(if (dev.isBlocked) "Unblock" else "Block")
            }
          }
        }
      }
    }

    // Guest Requests Section
    if (uiState.guestRequests.isNotEmpty()) {
      item {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            Icons.Filled.Forum,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
          )
          Spacer(Modifier.width(8.dp))
          Text(
            text = "Guest Video Requests (${uiState.guestRequests.size})",
            style = MaterialTheme.typography.titleMedium,
          )
        }
      }
      items(uiState.guestRequests, key = { it.id }) { req ->
        Card(
          modifier = Modifier.fillMaxWidth(),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "${req.senderName} (${req.senderIp})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
              )
              Text(
                text = req.message,
                style = MaterialTheme.typography.bodyMedium,
                textDecoration = if (req.isResolved) TextDecoration.LineThrough else null,
              )
            }
            Row {
              IconButton(
                onClick = { onToggleRequestResolved(req.id, !req.isResolved) },
                modifier = Modifier.testTag("resolve_request_${req.id}"),
              ) {
                Icon(
                  Icons.Filled.CheckCircle,
                  contentDescription = "Mark request resolved",
                  tint =
                    if (req.isResolved) LiveEmerald
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              IconButton(
                onClick = { onDeleteRequest(req.id) },
                modifier = Modifier.testTag("delete_request_${req.id}"),
              ) {
                Icon(
                  Icons.Filled.Delete,
                  contentDescription = "Delete request",
                  tint = MaterialTheme.colorScheme.error,
                )
              }
            }
          }
        }
      }
    }
  }

  if (showHostDialog) {
    var draftName by remember(uiState.security.customHostName) {
      mutableStateOf(uiState.security.customHostName)
    }
    val previewLabel =
      com.example.security.SecurityManager.sanitizeHostLabel(draftName).ifBlank { "srs" }
    AlertDialog(
      onDismissRequest = { showHostDialog = false },
      title = { Text("Customize .srs Link") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text = "Set any short name after http:// to customize your portal link:",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedTextField(
            value = draftName,
            onValueChange = { draftName = it },
            label = { Text("Site Name") },
            prefix = { Text("http://") },
            suffix = { Text(".srs") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("dashboard_srs_name_input"),
          )
          Text(
            text = "Viewer: http://$previewLabel.srs\nAdmin: http://$previewLabel.srs/admin.html\nmDNS (No Root): http://$previewLabel.local:${net.port}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
          )
          Text(
            text =
              "Note: Without root, Android blocks UDP port 53 & TCP port 80, so phone browsers resolve http://$previewLabel.local:${net.port} (mDNS) or http://<IP>:${net.port} unless router DNS points *.srs to this phone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onSaveCustomHostName(draftName)
            showHostDialog = false
          },
          enabled = com.example.security.SecurityManager.sanitizeHostLabel(draftName).length >= 2,
          modifier = Modifier.testTag("dashboard_save_srs_button"),
        ) {
          Text("Save Link")
        }
      },
      dismissButton = {
        TextButton(onClick = { showHostDialog = false }) { Text("Cancel") }
      },
    )
  }

  if (showWifiDialog) {
    var draftSsid by remember(uiState.security.hotspotSsid) {
      mutableStateOf(uiState.security.hotspotSsid)
    }
    AlertDialog(
      onDismissRequest = { showWifiDialog = false },
      title = { Text("Edit Wi-Fi Hotspot Name") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text =
              "Set your Open (No Password) Wi-Fi Name. Turn ON Portable Hotspot with Security = None so viewers auto-connect once saved when their Wi-Fi is ON.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedTextField(
            value = draftSsid,
            onValueChange = { draftSsid = it },
            label = { Text("Wi-Fi Name (SSID)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("dashboard_wifi_ssid_input"),
          )
          OutlinedButton(
            onClick = {
              onSaveHotspotSsid(draftSsid)
              FormatUtils.copyToClipboard(context, "Wi-Fi Name", draftSsid.trim())
              FormatUtils.openHotspotSettings(context)
            },
            modifier = Modifier.fillMaxWidth().testTag("dashboard_open_hotspot_settings_btn"),
          ) {
            Text("Save, Copy & Open Hotspot Settings")
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onSaveHotspotSsid(draftSsid)
            showWifiDialog = false
          },
          enabled = com.example.security.SecurityManager.sanitizeWifiSsid(draftSsid).isNotBlank(),
          modifier = Modifier.testTag("dashboard_save_wifi_button"),
        ) {
          Text("Save Wi-Fi Name")
        }
      },
      dismissButton = {
        TextButton(onClick = { showWifiDialog = false }) { Text("Cancel") }
      },
    )
  }
}

@Composable
private fun StatusPill(status: NetworkStatus) {
  val (label, dotColor) =
    when (status) {
      NetworkStatus.LIVE -> "LIVE" to LiveEmerald
      NetworkStatus.STARTING -> "STARTING" to MaterialTheme.colorScheme.secondary
      NetworkStatus.ERROR -> "ERROR" to MaterialTheme.colorScheme.error
      NetworkStatus.OFFLINE -> "OFFLINE" to MaterialTheme.colorScheme.onSurfaceVariant
    }
  Surface(
    color = dotColor.copy(alpha = 0.16f),
    shape = RoundedCornerShape(999.dp),
    border = BorderStroke(1.dp, dotColor.copy(alpha = 0.5f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
      Spacer(Modifier.width(6.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = dotColor,
      )
    }
  }
}

@Composable
private fun CopyInfoRow(label: String, value: String, onCopy: () -> Unit) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Text(text = value, style = MaterialTheme.typography.labelMedium)
    }
    IconButton(onClick = onCopy) {
      Icon(
        Icons.Filled.ContentCopy,
        contentDescription = "Copy $label",
        modifier = Modifier.size(18.dp),
      )
    }
  }
}

@Composable
private fun StatCard(
  title: String,
  value: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(
    onClick = onClick,
    modifier = modifier,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
      Text(value, style = MaterialTheme.typography.titleLarge)
      Text(
        title,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}
