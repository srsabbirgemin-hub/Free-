package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ui.MainUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SecurityScreen(
  uiState: MainUiState,
  onLockAdmin: () -> Unit,
  onChangePassword: (current: String, next: String) -> Unit,
  onToggleWebAdmin: (Boolean) -> Unit,
  onToggleGuestDownload: (Boolean) -> Unit,
  onConfigureGuestPin: (String) -> Unit,
  onDisableGuestPin: () -> Unit,
  onRevokeSessions: () -> Unit,
  onSetMaxUploadMb: (Long) -> Unit,
) {
  var currentPass by remember { mutableStateOf("") }
  var newPass by remember { mutableStateOf("") }
  var guestPinInput by remember { mutableStateOf("") }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    // Session & Lock Card
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("Admin Console (${uiState.security.adminUsername})", style = MaterialTheme.typography.titleMedium)
          }
          Text(
            text = "Guest viewers have strictly read-only access to browse and stream videos. Admin credentials are salted and hashed locally with PBKDF2-HMAC-SHA256.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedButton(
            onClick = onLockAdmin,
            modifier = Modifier.fillMaxWidth().testTag("lock_admin_button"),
          ) {
            Icon(Icons.Filled.Lock, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Lock Admin App Now")
          }
        }
      }
    }

    // Guest Access Controls: Download & Room PIN
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Filled.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Spacer(Modifier.width(8.dp))
              Column {
                Text("Allow Guest Downloads", style = MaterialTheme.typography.titleMedium)
                Text(
                  text = "Show Download button on browser player",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            Switch(
              checked = uiState.security.allowGuestDownload,
              onCheckedChange = onToggleGuestDownload,
              modifier = Modifier.testTag("toggle_guest_download_switch"),
            )
          }

          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Pin, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(
              text =
                if (uiState.security.guestPinEnabled) "Guest Room PIN: ENABLED"
                else "Guest Room PIN: OPEN ACCESS",
              style = MaterialTheme.typography.titleMedium,
            )
          }

          OutlinedTextField(
            value = guestPinInput,
            onValueChange = { guestPinInput = it },
            label = { Text("Set Room PIN (4-12 digits/chars)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().testTag("guest_pin_input"),
          )

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = {
                onConfigureGuestPin(guestPinInput)
                guestPinInput = ""
              },
              enabled = guestPinInput.trim().length >= 4,
              modifier = Modifier.weight(1f).testTag("enable_guest_pin_button"),
            ) {
              Text(if (uiState.security.guestPinEnabled) "Update PIN" else "Enable PIN")
            }
            if (uiState.security.guestPinEnabled) {
              OutlinedButton(
                onClick = onDisableGuestPin,
                modifier = Modifier.weight(1f).testTag("disable_guest_pin_button"),
              ) {
                Text("Disable PIN")
              }
            }
          }
        }
      }
    }

    // Remote Web Admin Controls
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Web Browser Admin API", style = MaterialTheme.typography.titleMedium)
              Text(
                text = "Allow authenticated Edit/Delete from browser (${uiState.activeWebSessions} active sessions)",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = uiState.security.webAdminEnabled,
              onCheckedChange = onToggleWebAdmin,
              modifier = Modifier.testTag("toggle_web_admin_switch"),
            )
          }

          if (uiState.activeWebSessions > 0) {
            OutlinedButton(
              onClick = onRevokeSessions,
              modifier = Modifier.fillMaxWidth().testTag("revoke_sessions_button"),
            ) {
              Text("Revoke All Browser Admin Sessions")
            }
          }
        }
      }
    }

    // Upload File Size Limit
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("Upload File Validation & Limit", style = MaterialTheme.typography.titleMedium)
          }
          Text(
            text = "Only verified video formats (MP4, MKV, WebM, MOV, M4V, 3GP) and SRT/VTT subtitles are accepted with path confinement.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(512L, 1024L, 2048L, 4096L).forEach { mb ->
              FilterChip(
                selected = uiState.security.maxUploadSizeMb == mb,
                onClick = { onSetMaxUploadMb(mb) },
                label = { Text(if (mb >= 1024L) "${mb / 1024} GB" else "$mb MB") },
                modifier = Modifier.testTag("max_size_chip_$mb"),
              )
            }
          }
        }
      }
    }

    // Change Password Card
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Change Admin Password", style = MaterialTheme.typography.titleMedium)
          OutlinedTextField(
            value = currentPass,
            onValueChange = { currentPass = it },
            label = { Text("Current Password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().testTag("current_password_input"),
          )
          OutlinedTextField(
            value = newPass,
            onValueChange = { newPass = it },
            label = { Text("New Password (min 6 chars)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().testTag("new_password_input"),
          )
          uiState.auth.authError?.let { err ->
            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
          }
          uiState.auth.statusMessage?.let { msg ->
            Text(msg, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
          }
          Button(
            onClick = {
              onChangePassword(currentPass, newPass)
              currentPass = ""
              newPass = ""
            },
            enabled = currentPass.isNotBlank() && newPass.length >= 6,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("update_password_button"),
          ) {
            Text("Update Password")
          }
        }
      }
    }

    // Quick Bangla User Guide
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("সহজ বাংলা ব্যবহার নির্দেশিকা", style = MaterialTheme.typography.titleMedium)
          }
          Text(
            text =
              "১. Videos ট্যাব থেকে এক বা একাধিক ভিডিও এবং চাইলে সাবটাইটেল (.srt/.vtt) যোগ করুন।\n" +
                "২. Dashboard থেকে Local-Only Hotspot বা Wi-Fi Direct বেছে নিয়ে Start Network চাপুন।\n" +
                "৩. অন্য ফোনের Wi-Fi দিয়ে স্ক্রিনে দেখানো Wi-Fi নাম ও পাসওয়ার্ড (অথবা QR Code) দিয়ে কানেক্ট করুন।\n" +
                "৪. এরপর ব্রাউজারে লিংক খুললেই ইন্টারনেট ছাড়া ভিডিও, সাবটাইটেল, Continue Watching ও Request ফিচার কাজ করবে!",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}
