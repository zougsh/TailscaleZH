// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 分发仓 `/releases/latest` 响应里用到的字段（其余忽略）。 */
@Serializable
data class UpdateRelease(
    @SerialName("tag_name") val tagName: String = "",
    val assets: List<UpdateAsset> = emptyList(),
)

@Serializable data class UpdateAsset(val name: String = "")

/** 分发仓 `version.json`；未知字段忽略——将来只加字段不改 schema，老客户端才不会被卡死。 */
@Serializable
data class UpdateManifest(
    val schema: Int = 0,
    val latestVer: String = "",
    val releaseNotes: String = "",
    val android: AndroidArtifact? = null,
)

@Serializable
data class AndroidArtifact(
    val version: String = "",
    val versionCode: Long = 0,
    val file: String = "",
    val sha256: String = "",
)

/** 校验通过、可供下载的更新。 */
data class UpdateInfo(
    val version: String,
    val versionCode: Long,
    val file: String,
    val sha256: String,
    val notes: String,
)

object UpdateManifestParser {
  /** 更新说明最多保留的字符数（界面只做摘要展示）。 */
  const val MAX_NOTES_CHARS = 2000

  /**
   * 校验清单与发行一致，返回可供下载的更新；没有比当前更新的版本返回 null；清单与发行对不上、或 签名/哈希字段非法时抛
   * [IllegalArgumentException]（说明清单被改动或发布出错，不当作「已是最新」）。
   */
  fun validate(
      release: UpdateRelease,
      manifest: UpdateManifest,
      currentVersion: String,
      currentVersionCode: Long,
  ): UpdateInfo? {
    if (UpdateVersions.parse(manifest.latestVer) == null) {
      throw IllegalArgumentException("清单版本号非法")
    }
    if (release.tagName != "v" + manifest.latestVer) {
      throw IllegalArgumentException("清单版本与发行标签不一致")
    }
    if (UpdateVersions.compare(manifest.latestVer, currentVersion) <= 0) {
      return null
    }
    if (manifest.schema != 1) {
      throw IllegalArgumentException("清单 schema ${manifest.schema} 不受支持")
    }
    val artifact = manifest.android ?: throw IllegalArgumentException("清单缺少 Android 安装包信息")
    if (artifact.version != manifest.latestVer) {
      throw IllegalArgumentException("清单里的 Android 版本与最新版本不一致")
    }
    if (
        !UpdateVersions.isPlainFileName(artifact.file) ||
            release.assets.none { it.name == artifact.file }
    ) {
      throw IllegalArgumentException("清单里的安装包不在该发行的附件中")
    }
    val expectedCode =
        UpdateVersions.versionCodeFor(manifest.latestVer)
            ?: throw IllegalArgumentException("清单版本号不符合发版规则（minor/patch 需为 0-9）")
    if (artifact.versionCode != expectedCode) {
      throw IllegalArgumentException("清单里的 versionCode 与版本号不一致")
    }
    if (artifact.versionCode <= currentVersionCode) {
      throw IllegalArgumentException("清单里的安装包不比当前版本新")
    }
    val sha256 = artifact.sha256.lowercase()
    if (!UpdateVersions.isSha256Hex(sha256)) {
      throw IllegalArgumentException("清单里的安装包哈希非法")
    }
    return UpdateInfo(
        version = manifest.latestVer,
        versionCode = artifact.versionCode,
        file = artifact.file,
        sha256 = sha256,
        notes = manifest.releaseNotes.trim().take(MAX_NOTES_CHARS),
    )
  }
}

object UpdateVersions {
  private const val MAX_PART_DIGITS = 6

  /** 解析 X.Y.Z 三段非负整数（发版规则逐级进位，比较只按数值）；非法返回 null。 */
  fun parse(version: String): IntArray? {
    val parts = version.split(".")
    if (parts.size != 3) return null
    val numbers = IntArray(3)
    for (i in parts.indices) {
      val part = parts[i]
      if (part.isEmpty() || part.length > MAX_PART_DIGITS) return null
      if (part.any { it !in '0'..'9' }) return null
      numbers[i] = part.toInt()
    }
    return numbers
  }

  /** 按发版规则换算 versionCode：X*10000 + Y*100 + Z；minor/patch 须为单数字（0-9），否则返回 null。 */
  fun versionCodeFor(version: String): Long? {
    val p = parse(version) ?: return null
    if (p[1] > 9 || p[2] > 9) return null
    return p[0] * 10000L + p[1] * 100L + p[2]
  }

  /** 按 X.Y.Z 数值比较；非法版本视为最小。 */
  fun compare(a: String, b: String): Int {
    val pa = parse(a)
    val pb = parse(b)
    if (pa == null || pb == null) {
      return if (pa == null && pb == null) 0 else if (pa == null) -1 else 1
    }
    for (i in 0..2) {
      if (pa[i] != pb[i]) return if (pa[i] < pb[i]) -1 else 1
    }
    return 0
  }

  /** 只接受纯文件名：无路径分隔、无 `..`、无控制字符——清单里的 file 会被拼进下载路径。 */
  fun isPlainFileName(name: String): Boolean {
    if (name.isEmpty() || name.length > 200 || name.contains("..")) return false
    if (name.any { it == '/' || it == '\\' || it == ':' || it < ' ' || it == '\u007f' }) {
      return false
    }
    return true
  }

  fun isSha256Hex(value: String): Boolean =
      value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }
}
