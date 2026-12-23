// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.update

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class UpdateModelsTest {
  private val digest = "ab".repeat(32)
  private val FILE = "TailscaleZH-Android-9.9.9-arm64-v8a.apk"

  private fun artifact(
      version: String = "9.9.9",
      versionCode: Long = 90909L,
      file: String = FILE,
      sha256: String = digest,
  ) = AndroidArtifact(version = version, versionCode = versionCode, file = file, sha256 = sha256)

  private fun manifest(
      latest: String = "9.9.9",
      schema: Int = 1,
      artifact: AndroidArtifact? = artifact(version = latest),
      notes: String = "  修复若干问题  ",
  ) =
      UpdateManifest(
          schema = schema,
          latestVer = latest,
          releaseNotes = notes,
          android = artifact,
      )

  private fun release(tag: String = "v9.9.9", assets: List<String> = listOf("version.json", FILE)) =
      UpdateRelease(tagName = tag, assets = assets.map { UpdateAsset(it) })

  private fun validate(
      release: UpdateRelease = release(),
      manifest: UpdateManifest = manifest(),
      currentVersion: String = "1.2.5",
      currentVersionCode: Long = 10205L,
  ) = UpdateManifestParser.validate(release, manifest, currentVersion, currentVersionCode)

  @Test
  fun versionParsingAndCarryRule() {
    for (bad in
        listOf(
            "",
            "1",
            "1.2",
            "1.2.3.4",
            "v1.2.3",
            "1.2.x",
            "1..3",
            "1.2.3-",
            "1.2. 3",
            "1.2.1234567",
            "１.２.３",
        )) {
      assertNull("应拒绝非法版本号 $bad", UpdateVersions.parse(bad))
    }
    val cases =
        listOf(
            Triple("1.2.5", "1.2.5", 0),
            Triple("1.2.5", "1.2.4", 1),
            Triple("1.2.9", "1.3.0", -1), // 进位规则：1.2.9 之后是 1.3.0
            Triple("1.9.9", "2.0.0", -1),
            Triple("10.0.0", "9.9.9", 1),
            Triple("2.0.0", "1.9.9", 1),
            Triple("bad", "1.0.0", -1),
            Triple("1.0.0", "bad", 1),
            Triple("bad", "worse", 0),
        )
    for ((a, b, want) in cases) {
      assertEquals("compare($a,$b)", want, UpdateVersions.compare(a, b))
    }
  }

  @Test
  fun fileNameAndHashRules() {
    for (ok in listOf(FILE, "a b.apk", "版本.apk")) assertTrue(ok, UpdateVersions.isPlainFileName(ok))
    val bad =
        listOf(
            "",
            "../x.apk",
            "a/b.apk",
            """a\b.apk""",
            "C:x.apk",
            "x.apk:ads",
            "..",
            "a..b.apk",
            "x\u0001.apk",
            "a".repeat(201),
        )
    for (name in bad) assertFalse(name, UpdateVersions.isPlainFileName(name))
    assertTrue(UpdateVersions.isSha256Hex(digest))
    for (hash in listOf("", "abcd", "zz".repeat(32), "ab".repeat(31), "AB".repeat(32), " ")) {
      assertFalse(hash, UpdateVersions.isSha256Hex(hash))
    }
  }

  @Test
  fun validManifestProducesUpdateInfo() {
    val info = validate()
    assertNotNull(info)
    info!!
    assertEquals("9.9.9", info.version)
    assertEquals(90909L, info.versionCode)
    assertEquals(10205L, UpdateVersions.versionCodeFor("1.2.5"))
    assertNull(UpdateVersions.versionCodeFor("1.2.10"))
    assertEquals(FILE, info.file)
    assertEquals(digest, info.sha256)
    assertEquals("修复若干问题", info.notes)
    // 哈希大写归一化为小写。
    val upper = validate(manifest = manifest(artifact = artifact(sha256 = digest.uppercase())))
    assertEquals(digest, upper!!.sha256)
  }

  @Test
  fun noUpdateWhenNotNewer() {
    for (version in listOf("1.2.5", "1.2.4", "1.0.0")) {
      assertNull(
          "版本 $version 不应提示更新",
          validate(
              release = release("v$version", listOf("x.apk")),
              manifest =
                  manifest(latest = version, schema = 0, artifact = artifact(version, 0, "", "no")),
          ),
      )
    }
  }

  @Test
  fun inconsistentManifestsAreRejected() {
    val cases =
        listOf(
            Triple("标签与清单不一致", release("v9.9.8"), manifest()),
            Triple("版本号非法", release("v9.9"), manifest(latest = "9.9")),
            Triple("schema 不支持", release(), manifest(schema = 2)),
            Triple("缺少 Android 信息", release(), manifest(artifact = null)),
            Triple("平台版本不一致", release(), manifest(artifact = artifact(version = "9.9.8"))),
            Triple("文件带路径", release(), manifest(artifact = artifact(file = "../$FILE"))),
            Triple("文件不在附件", release(), manifest(artifact = artifact(file = "other.apk"))),
            Triple("版本号不比当前新", release(), manifest(artifact = artifact(versionCode = 10205L))),
            Triple(
                "versionCode 与版本号不一致",
                release(),
                manifest(artifact = artifact(versionCode = 90908L)),
            ),
            Triple(
                "minor/patch 超单数字",
                release("v9.9.10", listOf("version.json", FILE)),
                manifest(
                    latest = "9.9.10",
                    artifact = artifact(version = "9.9.10", versionCode = 90910L),
                ),
            ),
            Triple("哈希长度错", release(), manifest(artifact = artifact(sha256 = "abcd"))),
            Triple("哈希非 hex", release(), manifest(artifact = artifact(sha256 = "zz".repeat(32)))),
        )
    for ((name, release, manifest) in cases) {
      try {
        validate(release, manifest)
        fail("$name：应被拒绝")
      } catch (e: IllegalArgumentException) {
        // 期望：清单与发行对不上时必须拒绝，不能当作「已是最新」
      }
    }
  }

  @Test
  fun longNotesAreTruncatedByCharacters() {
    val info = validate(manifest = manifest(notes = "更".repeat(5000)))!!
    assertEquals(UpdateManifestParser.MAX_NOTES_CHARS, info.notes.length)
  }

  @Test
  fun realManifestShapeParsesIncludingUnknownFields() {
    // 与发版脚本写出的 version.json 同形；windows 与将来的字段一律忽略。
    val json = Json { ignoreUnknownKeys = true }
    val text =
        """
        {"schema":1,"latestVer":"9.9.9","releaseNotes":"1. 修复<br>2. 改进",
         "android":{"version":"9.9.9","versionCode":90909,"file":"$FILE","sha256":"$digest","future":1},
         "windows":{"version":"9.9.9","file":"TailscaleZH-Setup-9.9.9.exe","sha256":"${"cd".repeat(32)}","signature":"AAAA"}}
        """
            .trimIndent()
    val manifest = json.decodeFromString<UpdateManifest>(text)
    val info = validate(manifest = manifest)
    assertEquals("9.9.9", info!!.version)
    assertEquals(90909L, info.versionCode)
  }

  @Test
  fun realReleaseShapeParses() {
    // 与 Gitea /api/v1/repos/<owner>/<repo>/releases/latest 的响应同形（节选）。
    val json = Json { ignoreUnknownKeys = true }
    val text =
        """
        {"id":33,"tag_name":"v9.9.9","name":"v9.9.9","draft":false,"prerelease":false,
         "assets":[{"id":1,"name":"version.json","size":900,"uuid":"x"},
                   {"id":2,"name":"$FILE","size":31089451,"uuid":"y"}],
         "author":{"login":"zougsh"},"html_url":"https://git.example/zougsh/repo/releases/tag/v9.9.9"}
        """
            .trimIndent()
    val release = json.decodeFromString<UpdateRelease>(text)
    assertEquals("v9.9.9", release.tagName)
    assertEquals(listOf("version.json", FILE), release.assets.map { it.name })
  }
}
