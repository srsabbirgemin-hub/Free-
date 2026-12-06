package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R

@Composable
fun AdminGateScreen(
  isSetupMode: Boolean,
  defaultUsername: String,
  errorMessage: String?,
  onSubmit: (username: String, password: String) -> Unit,
) {
  var username by remember(defaultUsername) { mutableStateOf(defaultUsername.ifBlank { "admin" }) }
  var password by remember { mutableStateOf("") }
  var confirmPassword by remember { mutableStateOf("") }
  var showPassword by remember { mutableStateOf(false) }
  var localError by remember { mutableStateOf<String?>(null) }

  Box(
    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding(),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      modifier =
        Modifier.widthIn(max = 460.dp)
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(20.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(20.dp)),
      ) {
        Image(
          painter = painterResource(id = R.drawable.img_hero_network),
          contentDescription = "StreamBox offline broadcast studio banner",
          modifier = Modifier.fillMaxSize(),
          contentScale = ContentScale.Crop,
        )
        Box(
          modifier =
            Modifier.fillMaxSize()
              .background(
                Brush.verticalGradient(
                  listOf(Color.Transparent, MaterialTheme.colorScheme.background.copy(alpha = 0.88f))
                )
              )
        )
        Column(
          modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
        ) {
          Text(
            text = "StreamBox",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.primary,
          )
          Text(
            text = "Offline Wireless Video Network",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
      }

      Spacer(Modifier.height(18.dp))

      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.large,
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(12.dp),
          ) {
            Icon(
              imageVector = if (isSetupMode) Icons.Filled.Security else Icons.Filled.Lock,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(10.dp).size(24.dp),
            )
          }

          Text(
            text = if (isSetupMode) "Create Admin Credentials" else "Unlock Admin Studio",
            style = MaterialTheme.typography.headlineSmall,
          )
          Text(
            text =
              if (isSetupMode) {
                "Set an offline admin username and password (stored securely with PBKDF2-HMAC-SHA256). Guest viewers on other phones never need to log in."
              } else {
                "Sign in to manage wireless broadcasts, upload videos, and monitor connected devices."
              },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          OutlinedTextField(
            value = username,
            onValueChange = {
              username = it
              localError = null
            },
            label = { Text("Admin Username") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("admin_username_input"),
          )

          OutlinedTextField(
            value = password,
            onValueChange = {
              password = it
              localError = null
            },
            label = { Text("Password (min 6 chars)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation =
              if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
              IconButton(onClick = { showPassword = !showPassword }) {
                Icon(
                  imageVector =
                    if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                  contentDescription = if (showPassword) "Hide password" else "Show password",
                )
              }
            },
            modifier = Modifier.fillMaxWidth().testTag("admin_password_input"),
          )

          if (isSetupMode) {
            OutlinedTextField(
              value = confirmPassword,
              onValueChange = {
                confirmPassword = it
                localError = null
              },
              label = { Text("Confirm Password") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
              visualTransformation =
                if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
              modifier = Modifier.fillMaxWidth().testTag("admin_confirm_password_input"),
            )
          }

          val displayError = localError ?: errorMessage
          if (!displayError.isNullOrBlank()) {
            Text(
              text = displayError,
              color = MaterialTheme.colorScheme.error,
              style = MaterialTheme.typography.bodyMedium,
            )
          }

          Spacer(Modifier.height(4.dp))

          Button(
            onClick = {
              if (isSetupMode && password != confirmPassword) {
                localError = "Passwords do not match"
                return@Button
              }
              onSubmit(username.trim(), password)
            },
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("admin_auth_submit_button"),
          ) {
            Text(if (isSetupMode) "Save & Enter Studio" else "Unlock Studio")
          }
        }
      }
    }
  }
}
