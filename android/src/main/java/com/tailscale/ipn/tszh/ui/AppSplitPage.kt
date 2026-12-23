// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.split.AppListState
import com.tailscale.ipn.tszh.split.InstalledAppItem
import com.tailscale.ipn.tszh.split.SplitMode
import com.tailscale.ipn.tszh.split.SplitTunnelViewModel
import com.tailscale.ipn.util.TSLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 应用分流页（网络页签的子页签）：全部应用 / 排除所选 / 仅所选；选择先改本地草稿，点「应用」才保存并按需重启隧道生效。 */
@Composable
fun AppSplitPage(vm: SplitTunnelViewModel, onExit: () -> Unit) {
  val ui by vm.ui.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val activity = remember(context) { context.findActivity() }
  var showDiscardConfirm by remember { mutableStateOf(false) }
  val requestBack: () -> Unit = { if (ui.dirty) showDiscardConfirm = true else onExit() }

  BackHandler { requestBack() }
  DisposableEffect(activity) {
    vm.onEnter()
    onDispose {
      // 深色模式/字体缩放等配置变更也会重建页面，此时保留草稿；真正离开页面才丢弃。
      if (activity?.isChangingConfigurations != true) vm.onLeave()
    }
  }
  // 从系统权限页授权返回时自动重读应用列表；退后台不丢弃未应用的改动。
  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }

  if (showDiscardConfirm) {
    AlertDialog(
        onDismissRequest = { showDiscardConfirm = false },
        title = { Text(TszhStrings.SPLIT_DISCARD_TITLE) },
        text = { Text(TszhStrings.SPLIT_DISCARD_TEXT) },
        confirmButton = {
          TextButton(
              onClick = {
                showDiscardConfirm = false
                onExit()
              }
          ) {
            Text(TszhStrings.SPLIT_DISCARD_OK)
          }
        },
        dismissButton = {
          TextButton(onClick = { showDiscardConfirm = false }) { Text(TszhStrings.cancelLabel()) }
        },
    )
  }

  if (ui.showModeConfirm) {
    AlertDialog(
        onDismissRequest = vm::cancelModeSwitch,
        title = { Text(TszhStrings.SPLIT_MODE_CONFIRM_TITLE) },
        text = { Text(TszhStrings.SPLIT_MODE_CONFIRM_TEXT) },
        confirmButton = {
          TextButton(onClick = vm::confirmModeSwitch) { Text(TszhStrings.SPLIT_MODE_CONFIRM_OK) }
        },
        dismissButton = {
          TextButton(onClick = vm::cancelModeSwitch) { Text(TszhStrings.cancelLabel()) }
        },
    )
  }

  val visibleApps = ui.visibleApps
  Column(modifier = Modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp)) {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ModeChip(
            text = TszhStrings.SPLIT_MODE_ALL,
            selected = ui.mode == SplitMode.ALL,
            enabled = !ui.mdmLocked,
            onClick = { vm.requestAllApps() },
            modifier = Modifier.weight(1f),
        )
        ModeChip(
            text = TszhStrings.SPLIT_MODE_EXCLUDE,
            selected = ui.mode == SplitMode.EXCLUDE,
            enabled = !ui.mdmLocked,
            onClick = { vm.requestModeSwitch(false) },
            modifier = Modifier.weight(1f),
        )
        ModeChip(
            text = TszhStrings.SPLIT_MODE_INCLUDE,
            selected = ui.mode == SplitMode.INCLUDE,
            enabled = !ui.mdmLocked,
            onClick = { vm.requestModeSwitch(true) },
            modifier = Modifier.weight(1f),
        )
      }
      Spacer(Modifier.height(8.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = TszhStrings.splitModeHint(ui.mode, ui.selected.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (ui.selected.isNotEmpty()) {
          Spacer(Modifier.width(8.dp))
          Text(
              text = TszhStrings.splitSelectedCount(ui.allowSelected, ui.selected.size),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
          )
        }
      }
      Spacer(Modifier.height(8.dp))
      // 搜索框只跟着应用列表出现：读不到列表时它只会让人以为要手工输入包名
      when (ui.appList) {
        AppListState.LOADING,
        AppListState.READY ->
            OutlinedTextField(
                value = ui.query,
                onValueChange = vm::onQueryChanged,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(TszhStrings.SPLIT_SEARCH_PLACEHOLDER) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                shape = MaterialTheme.shapes.medium,
            )
        else -> Unit
      }
      ui.loadError?.let { message ->
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
              text = message,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
              modifier = Modifier.weight(1f),
          )
          TextButton(onClick = vm::reloadApps) { Text(TszhStrings.SPLIT_RETRY) }
        }
      }
      ui.applyError?.let { message ->
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
              text = message,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
              modifier = Modifier.weight(1f),
          )
          TextButton(onClick = { vm.applyChanges() }) { Text(TszhStrings.SPLIT_RETRY) }
        }
      }
      if (ui.appList == AppListState.READY) {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
          FilterToggle(
              label = TszhStrings.SPLIT_SHOW_SYSTEM,
              checked = ui.showSystemApps,
              onCheckedChange = vm::setShowSystemApps,
          )
          FilterToggle(
              label = TszhStrings.SPLIT_SELECTED_ONLY,
              checked = ui.selectedOnly,
              onCheckedChange = vm::setSelectedOnly,
          )
        }
      }
      Spacer(Modifier.height(4.dp))
    }

    when (ui.appList) {
      AppListState.LOADING -> {
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
          CircularProgressIndicator()
          Spacer(Modifier.height(10.dp))
          Text(
              text = TszhStrings.SPLIT_LOADING,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      AppListState.UNAVAILABLE -> {
        AppsUnavailableHint(
            modifier = Modifier.fillMaxWidth().weight(1f),
            onOpenSettings = { openAppPermissionSettings(context) },
            onRetry = vm::reloadApps,
        )
      }
      AppListState.FAILED -> {
        // 错误文案与「重试」已在上方显示
        Spacer(Modifier.fillMaxWidth().weight(1f))
      }
      AppListState.READY ->
          if (visibleApps.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
              Text(
                  text = TszhStrings.SPLIT_EMPTY_APPS,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp),
            ) {
              items(visibleApps, key = { it.packageName }) { app ->
                AppRow(
                    app = app,
                    checked = ui.isChecked(app.packageName),
                    locked = !ui.isToggleEnabled(app.packageName),
                    builtIn = app.packageName in ui.builtInDisallowed,
                    onToggle = { checkedNow -> vm.setSelected(app.packageName, checkedNow) },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
              }
            }
          }
    }
    if (ui.canApply || ui.appList == AppListState.READY) {
      Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (ui.dirty) {
          Text(
              text = TszhStrings.SPLIT_DIRTY_HINT,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.primary,
          )
          Spacer(Modifier.height(4.dp))
        }
        Button(
            onClick = { vm.applyChanges() },
            enabled = ui.canApply,
            modifier = Modifier.fillMaxWidth(),
        ) {
          Text(TszhStrings.SPLIT_APPLY)
        }
      }
    }
  }
}

/** 读不到应用列表时的引导：多数是系统（小米/红米等）限制读取应用列表，需要用户手动授权。 */
@Composable
private fun AppsUnavailableHint(
    modifier: Modifier,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
) {
  Column(
      modifier = modifier.padding(horizontal = 24.dp),
      verticalArrangement = Arrangement.Center,
      horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(
        text = TszhStrings.SPLIT_NO_APPS_TITLE,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = TszhStrings.SPLIT_NO_APPS_TEXT,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(8.dp))
    Row {
      Button(onClick = onOpenSettings) { Text(TszhStrings.SPLIT_OPEN_PERMISSIONS) }
      TextButton(onClick = onRetry) { Text(TszhStrings.SPLIT_RETRY) }
    }
  }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
      is Activity -> this
      is ContextWrapper -> baseContext.findActivity()
      else -> null
    }

/** 打开本应用的权限页：小米/红米直达安全中心的「权限管理」，其余系统回落到应用详情页。 */
private fun openAppPermissionSettings(context: Context) {
  val miuiEditor =
      Intent("miui.intent.action.APP_PERM_EDITOR").apply {
        setClassName(
            "com.miui.securitycenter",
            "com.miui.permcenter.permissions.PermissionsEditorActivity",
        )
        putExtra("extra_pkgname", context.packageName)
      }
  val appDetails =
      Intent(
          Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
          Uri.fromParts("package", context.packageName, null),
      )
  // Context 即宿主 Activity，不带 NEW_TASK，系统返回键可直接回到本页
  val opened =
      runCatching { context.startActivity(miuiEditor) }.isSuccess ||
          runCatching { context.startActivity(appDetails) }.isSuccess
  if (!opened) TSLog.e("TszhSplit", "无法打开系统权限设置页：${context.packageName}")
}

@Composable
private fun FilterToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
  Row(
      modifier =
          Modifier.heightIn(min = 40.dp).toggleable(value = checked, role = Role.Checkbox) {
            onCheckedChange(!checked)
          },
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Checkbox(checked = checked, onCheckedChange = null)
    Spacer(Modifier.width(6.dp))
    Text(text = label, style = MaterialTheme.typography.bodySmall)
  }
}

@Composable
private fun ModeChip(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
  val background =
      if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
  val foreground =
      if (selected) MaterialTheme.colorScheme.onPrimary
      else MaterialTheme.colorScheme.onSurfaceVariant
  Box(
      modifier =
          modifier
              .clip(RoundedCornerShape(50))
              .background(background)
              .clickable(enabled = enabled && !selected) { onClick() }
              .padding(vertical = 8.dp),
      contentAlignment = Alignment.Center,
  ) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = foreground,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun AppRow(
    app: InstalledAppItem,
    checked: Boolean,
    locked: Boolean,
    builtIn: Boolean,
    onToggle: (Boolean) -> Unit,
) {
  Row(
      modifier =
          Modifier.fillMaxWidth()
              .toggleable(value = checked, enabled = !locked, role = Role.Checkbox) {
                onToggle(!checked)
              }
              .padding(vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    AppIcon(app.packageName)
    Spacer(Modifier.width(12.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(
          text = app.name,
          style = MaterialTheme.typography.bodyLarge,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
      )
      Text(
          text = if (builtIn) TszhStrings.SPLIT_BUILTIN_LABEL else app.packageName,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
      )
    }
    Checkbox(checked = checked, onCheckedChange = null, enabled = !locked)
  }
}

@Composable
private fun AppIcon(packageName: String) {
  val context = LocalContext.current
  val bitmap by
      produceState<ImageBitmap?>(initialValue = null, packageName) {
        value =
            withContext(Dispatchers.IO) {
              runCatching {
                context.packageManager
                    .getApplicationIcon(packageName)
                    .toBitmap(ICON_SIZE_PX, ICON_SIZE_PX)
                    .asImageBitmap()
              }
                  .getOrNull()
            }
      }
  val image = bitmap
  if (image != null) {
    Image(bitmap = image, contentDescription = null, modifier = Modifier.size(40.dp))
  } else {
    Box(
        modifier =
            Modifier.size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
    )
  }
}

private const val ICON_SIZE_PX = 96
