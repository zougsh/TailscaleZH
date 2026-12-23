// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tailscale.ipn.tszh.core.BackendStateMapper
import com.tailscale.ipn.tszh.core.BackendUiState
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.register.RegisterEffect
import com.tailscale.ipn.tszh.register.RegisterUiState
import com.tailscale.ipn.tszh.register.RegisterViewModel

@Composable
fun RegisterPage(vm: RegisterViewModel, registerSub: RegisterSubTab) {
  val ui by vm.ui.collectAsStateWithLifecycle()
  val context = LocalContext.current

  DisposableEffect(Unit) { onDispose { vm.onLeave() } }
  LaunchedEffect(registerSub) {
    if (registerSub != RegisterSubTab.AUTHKEY) {
      vm.clearAuthKey()
    }
  }
  LaunchedEffect(Unit) {
    vm.effects.collect { effect ->
      when (effect) {
        is RegisterEffect.OpenUrl -> openAuthUrl(context, effect.url)
      }
    }
  }

  ui.logoutConfirmServer?.let { expectedServer ->
    AlertDialog(
        onDismissRequest = { vm.cancelLogout() },
        title = { Text(TszhStrings.REG_LOGOUT_CONFIRM_TITLE) },
        text = { Text(TszhStrings.logoutRisk(expectedServer)) },
        confirmButton = {
          TextButton(onClick = { vm.confirmLogout(expectedServer) }) {
            Text(TszhStrings.REG_LOGOUT_CONFIRM_OK)
          }
        },
        dismissButton = {
          TextButton(onClick = { vm.cancelLogout() }) { Text(TszhStrings.cancelLabel()) }
        },
    )
  }

  Column(
      modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
  ) {
    val showStatus = ui.backend != BackendUiState.NeedsLogin || !ui.message.isNullOrBlank()
    if (showStatus) {
      StatusCard(ui = ui, onLogout = vm::requestLogout)
      Spacer(Modifier.height(10.dp))
    }
    when (registerSub) {
      RegisterSubTab.BROWSER -> BrowserPanel(ui, vm)
      RegisterSubTab.AUTHKEY -> AuthKeyPanel(ui, vm)
    }
  }
}

@Composable
private fun StatusCard(ui: RegisterUiState, onLogout: () -> Unit) {
  Surface(
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 1.dp,
      shape = MaterialTheme.shapes.medium,
      modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
              text = BackendStateMapper.label(ui.backend),
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
          )
          Text(
              text = ui.actualServer ?: TszhStrings.REG_ACTUAL_SERVER_UNKNOWN,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
          )
        }
        if (ui.canLogout && ui.backend != BackendUiState.NeedsLogin) {
          Spacer(Modifier.width(8.dp))
          OutlinedButton(onClick = onLogout, enabled = !ui.busy) {
            Text(TszhStrings.REG_LOGOUT_BTN, color = Color(0xFFB91C1C))
          }
        }
      }
      ui.message
          ?.takeIf { it.isNotBlank() }
          ?.let { message ->
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color =
                    if (ui.canRegister) MaterialTheme.colorScheme.primary else Color(0xFFB45309),
            )
          }
    }
  }
}

@Composable
private fun BrowserPanel(ui: RegisterUiState, vm: RegisterViewModel) {
  Surface(
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 1.dp,
      shape = MaterialTheme.shapes.medium,
      modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      OutlinedTextField(
          value = ui.targetServer,
          onValueChange = vm::onTargetServerChanged,
          label = { Text(TszhStrings.REG_SERVER_INPUT_LABEL) },
          singleLine = true,
          enabled = !ui.busy,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
          modifier = Modifier.fillMaxWidth(),
      )
      Spacer(Modifier.height(10.dp))
      val hasLink = ui.authUrl != null
      Button(
          onClick = { if (hasLink) vm.openAuthUrl() else vm.startBrowserRegister() },
          enabled = if (hasLink) !ui.busy else ui.canRegister,
          modifier = Modifier.fillMaxWidth(),
      ) {
        Text(if (hasLink) TszhStrings.REG_OPEN_LOGIN_LINK else TszhStrings.REG_BROWSER_BTN)
      }
      if (hasLink) {
        Spacer(Modifier.height(4.dp))
        TextButton(
            onClick = vm::renewBrowserLogin,
            enabled = ui.canRegister && !ui.busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
          Text(TszhStrings.REG_RENEW_LOGIN_LINK)
        }
      }
    }
  }
}

@Composable
private fun AuthKeyPanel(ui: RegisterUiState, vm: RegisterViewModel) {
  Surface(
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 1.dp,
      shape = MaterialTheme.shapes.medium,
      modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      OutlinedTextField(
          value = ui.targetServer,
          onValueChange = vm::onTargetServerChanged,
          label = { Text(TszhStrings.REG_SERVER_INPUT_LABEL) },
          singleLine = true,
          enabled = ui.canRegister,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
          modifier = Modifier.fillMaxWidth(),
      )
      Spacer(Modifier.height(10.dp))
      OutlinedTextField(
          value = ui.authKey,
          onValueChange = vm::onAuthKeyChanged,
          label = { Text(TszhStrings.REG_KEY_LABEL) },
          placeholder = { Text(TszhStrings.REG_KEY_PLACEHOLDER) },
          singleLine = true,
          enabled = ui.canRegister,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
          modifier = Modifier.fillMaxWidth(),
      )
      Spacer(Modifier.height(10.dp))
      Button(
          onClick = vm::startAuthKeyRegister,
          enabled = ui.canRegister,
          modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
            when {
              ui.busy -> TszhStrings.REG_AUTHKEY_BTN_BUSY
              ui.backend == BackendUiState.NeedsMachineAuth -> TszhStrings.REG_AUTHKEY_BTN_APPROVAL
              ui.backend == BackendUiState.Running || ui.backend == BackendUiState.Stopped ->
                  TszhStrings.REG_AUTHKEY_BTN_DONE
              else -> TszhStrings.REG_AUTHKEY_BTN
            }
        )
      }
      Spacer(Modifier.height(10.dp))
      ExpandableNote(
          title = "接入码格式说明",
          content =
              TszhStrings.REG_AUTHKEY_FORMATS + "\n命令：headscale preauthkeys create --user <用户名>",
      )
    }
  }
}

@Composable
private fun ExpandableNote(title: String, content: String) {
  var expanded by remember { mutableStateOf(false) }
  Column(modifier = Modifier.fillMaxWidth()) {
    Text(
        text = (if (expanded) "▾ " else "▸ ") + title,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clickable { expanded = !expanded }.padding(vertical = 4.dp),
    )
    if (expanded) {
      Text(
          text = content,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

private fun openAuthUrl(context: Context, url: String) {
  try {
    val intent =
        CustomTabsIntent.Builder().build().intent.apply {
          data = url.toUri()
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    context.startActivity(intent)
  } catch (e: Exception) {
    try {
      val fallback =
          Intent(Intent.ACTION_VIEW, url.toUri()).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
      context.startActivity(fallback)
    } catch (_: Exception) {
      // 无可用浏览器时不崩溃
    }
  }
}
