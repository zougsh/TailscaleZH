// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
private const val FILE_PROVIDER_SUFFIX = ".updatefile"

/** 安装器端口：VM 只认这两个动作，Android 实现在 [AndroidUpdateInstaller]。 */
interface UpdateInstallerPort {
  /** 系统是否已允许本应用安装应用（Android 8+ 的「安装未知应用」开关）。 */
  fun canRequestPackageInstalls(): Boolean

  /**
   * 安装 [file]：先核对文件哈希、包名、版本名/版本码与清单一致、签名证书与本应用一致，再交给系统安装器（由系统界面让用户确认）。 任一预检不过或提交失败都抛异常，不把可疑文件交给系统。
   */
  suspend fun install(file: File, info: UpdateInfo)
}

/** 「安装未知应用」设置页意图（Android 8+）；直接指向本应用的开关页。 */
fun updateUnknownSourcesIntent(context: Context): Intent =
    Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}"),
    )

class AndroidUpdateInstaller(private val context: Context) : UpdateInstallerPort {
  override fun canRequestPackageInstalls(): Boolean =
      context.packageManager.canRequestPackageInstalls()

  override suspend fun install(file: File, info: UpdateInfo) =
      withContext(Dispatchers.IO) {
        // 提交安装前再算一遍哈希：防下载后到安装前缓存文件被异常改动。
        if (!sha256Hex(file).equals(info.sha256, ignoreCase = true)) {
          throw SecurityException("安装包校验失败（文件被改动）")
        }
        val pm = context.packageManager
        val archive =
            pm.getPackageArchiveInfo(file.path, signingFlags()) ?: throw IOException("安装包无法解析")
        if (archive.packageName != context.packageName) {
          throw SecurityException("安装包不是本应用")
        }
        // 预检绑定清单：APK 实际版本名/版本码必须就是清单声明的那一版（防展示与安装不一致）。
        if (
            archive.versionName != info.version ||
                PackageInfoCompat.getLongVersionCode(archive) != info.versionCode
        ) {
          throw SecurityException("安装包版本与清单不一致")
        }
        val current = pm.getPackageInfo(context.packageName, 0)
        if (
            PackageInfoCompat.getLongVersionCode(archive) <=
                PackageInfoCompat.getLongVersionCode(current)
        ) {
          throw SecurityException("安装包不比当前版本新")
        }
        // 系统安装器本就会拒绝不同签名的覆盖安装；这里提前比对（API 28–29 归档 signingInfo 为空时
        // 回退旧 signatures 字段），并比较全部签名者集合，免得用户点了系统确认才看到「应用未安装」。
        val mine = signerDigests(pm.getPackageInfo(context.packageName, signingFlags()))
        val theirs = signerDigests(archive)
        if (mine.isEmpty() || mine != theirs) {
          throw SecurityException("安装包签名与本应用不一致")
        }
        launchSystemInstaller(file)
      }

  private fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buffer = ByteArray(64 * 1024)
      while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        digest.update(buffer, 0, n)
      }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
  }

  private fun launchSystemInstaller(file: File) {
    // MIUI/HyperOS 的安装器在 Android 14 及以下直接拒绝 PackageInstaller 会话安装
    // （日志 "blocked session install because sdk version too low"：其 InstallStart 只在 SDK_INT > 34
    // 时放行），
    // 所以统一把安装包以 content:// 交给系统安装器，走普通文件安装路径（清单 .updatefile + res/xml/update_file_paths.xml）。
    val uri = FileProvider.getUriForFile(context, context.packageName + FILE_PROVIDER_SUFFIX, file)
    val intent =
        Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(uri, APK_MIME_TYPE)
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    try {
      context.startActivity(intent)
    } catch (e: Exception) {
      throw UpdateException("无法打开系统安装界面：${e.message}")
    }
  }

  private fun signingFlags(): Int =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        // 同时带旧标志：部分 API 28–29 设备解析 APK 归档时只给 GET_SIGNING_CERTIFICATES 会拿不到签名信息。
        @Suppress("DEPRECATION")
        PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
      } else {
        @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
      }

  private fun signerDigests(info: PackageInfo): List<String> {
    val signers: Array<Signature>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
          val current = info.signingInfo?.apkContentsSigners
          if (current != null && current.isNotEmpty()) {
            current
          } else {
            // 部分 API 28–29 设备归档解析 signingInfo 可能为空：回退旧 signatures 字段。
            @Suppress("DEPRECATION") info.signatures
          }
        } else {
          @Suppress("DEPRECATION") info.signatures
        }
    return signers
        ?.map {
          MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b ->
            "%02x".format(b)
          }
        }
        ?.sorted() ?: emptyList()
  }
}
