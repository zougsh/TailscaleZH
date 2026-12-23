// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.update

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateSourceTest {
  @get:Rule val temp = TemporaryFolder()

  private class FakeTransport(private val handler: (String) -> UpdateHttpResponse) :
      UpdateTransport {
    val urls = mutableListOf<String>()
    val userAgents = mutableListOf<String>()

    override fun open(url: String, userAgent: String): UpdateHttpResponse {
      urls += url
      userAgents += userAgent
      return handler(url)
    }
  }

  private fun reply(
      status: Int,
      body: String,
      location: String? = null,
      onDisconnect: () -> Unit = {},
  ) =
      UpdateHttpResponse(
          status = status,
          contentLength = body.toByteArray().size.toLong(),
          body = body.byteInputStream(),
          location = location,
          disconnectImpl = onDisconnect,
      )

  private fun source(
      transport: UpdateTransport,
      base: String = "https://git.example.test",
      checkTimeoutMs: Long = HttpUpdateSource.CHECK_TIMEOUT_MS,
  ) =
      HttpUpdateSource(
          base = base,
          owner = "zougsh",
          repo = "tailscalezh-public",
          currentVersion = "1.2.5",
          currentVersionCode = 10205L,
          userAgent = "TailscaleZH/1.2.5 (Android)",
          transport = transport,
          checkTimeoutMs = checkTimeoutMs,
      )

  private val digest = "ab".repeat(32)
  private val FILE = "TailscaleZH-Android-9.9.9-arm64-v8a.apk"
  private val LATEST =
      "https://git.example.test/api/v1/repos/zougsh/tailscalezh-public/releases/latest"
  private val MANIFEST =
      "https://git.example.test/zougsh/tailscalezh-public/releases/download/v9.9.9/version.json"
  private val APK =
      "https://git.example.test/zougsh/tailscalezh-public/releases/download/v9.9.9/$FILE"

  private val releaseJson =
      """{"tag_name":"v9.9.9","assets":[{"name":"version.json"},{"name":"$FILE"}],"author":{"login":"zougsh"}}"""
  private val manifestJson =
      """{"schema":1,"latestVer":"9.9.9","releaseNotes":"修复若干问题","android":{"version":"9.9.9","versionCode":90909,"file":"$FILE","sha256":"$digest"},"windows":{"signature":"AAAA"}}"""

  @Test
  fun baseMustBeBareHttpsHost() {
    for (bad in
        listOf(
            "http://git.example.test",
            "https://user:pw@git.example.test",
            "https://git.example.test/sub",
            "https://git.example.test?x=1",
            "ftp://git.example.test",
        )) {
      try {
        source(FakeTransport { reply(200, "") }, bad)
        fail("应拒绝升级源地址 $bad")
      } catch (e: IllegalArgumentException) {
        // 期望
      }
    }
  }

  @Test
  fun fetchReadsLatestThenManifestOnSameHost() = runBlocking {
    val transport = FakeTransport { url ->
      when (url) {
        LATEST -> reply(200, releaseJson)
        MANIFEST -> reply(200, manifestJson)
        else -> reply(404, "")
      }
    }
    val info = source(transport).fetchUpdate()
    assertEquals(listOf(LATEST, MANIFEST), transport.urls)
    assertTrue(transport.userAgents.all { it == "TailscaleZH/1.2.5 (Android)" })
    assertEquals("9.9.9", info!!.version)
    assertEquals(90909L, info.versionCode)
    assertEquals(FILE, info.file)
    assertEquals(digest, info.sha256)
  }

  @Test
  fun fetchReportsTransportAndManifestProblems() = runBlocking {
    suspend fun expect(url: String, respond: () -> UpdateHttpResponse, type: Class<out Throwable>) {
      val transport = FakeTransport { if (it == url) respond() else reply(200, releaseJson) }
      try {
        source(transport).fetchUpdate()
        fail("应失败：$url")
      } catch (e: Throwable) {
        assertTrue("意外类型 ${e.javaClass}：$e", type.isInstance(e))
      }
    }
    expect(LATEST, { reply(404, "") }, UpdateException::class.java)
    expect(LATEST, { reply(200, "<html>") }, SerializationException::class.java)
    expect(MANIFEST, { reply(500, "") }, UpdateException::class.java)
    expect(MANIFEST, { reply(200, "{oops") }, SerializationException::class.java)
    // 响应体超过清单上限（已读够上限仍没读完）。
    expect(
        MANIFEST,
        { reply(200, " ".repeat(HttpUpdateSource.MAX_MANIFEST_BYTES + 16)) },
        UpdateException::class.java,
    )
    // 真实网络异常原样上抛，由 VM 归为「网络不可用」。
    val offline = FakeTransport { throw IOException("unreachable") }
    try {
      source(offline).fetchUpdate()
      fail("应失败")
    } catch (e: IOException) {
      assertFalse(e is UpdateException)
    }
  }

  @Test
  fun fetchRejectsTagsThatAreNotVersionsBeforeTouchingManifest() = runBlocking {
    for (tag in listOf("../../x", "9.9.9", "v9.9", "release")) {
      val transport = FakeTransport { url ->
        if (url == LATEST) reply(200, """{"tag_name":"$tag","assets":[]}""")
        else reply(200, manifestJson)
      }
      try {
        source(transport).fetchUpdate()
        fail("应拒绝标签 $tag")
      } catch (e: IllegalArgumentException) {
        assertEquals(listOf(LATEST), transport.urls)
      }
    }
  }

  @Test
  fun redirectsStayOnPinnedHost() = runBlocking {
    // 跳到别的主机：拒绝。
    val evil = FakeTransport { url ->
      when (url) {
        LATEST -> reply(200, releaseJson)
        else -> reply(302, "", location = "https://cdn.example.test/version.json")
      }
    }
    try {
      source(evil).fetchUpdate()
      fail("应拒绝跨主机跳转")
    } catch (e: UpdateException) {
      assertTrue(e.message!!.contains("重定向到了其他地址"))
      assertEquals(2, evil.urls.size)
    }
    // 同主机相对地址：跟随（最多 5 跳）。
    val same = FakeTransport { url ->
      when {
        url == LATEST -> reply(200, releaseJson)
        url == MANIFEST -> reply(302, "", location = "/attachments/abc")
        url.endsWith("/attachments/abc") -> reply(200, manifestJson)
        else -> reply(404, "")
      }
    }
    assertEquals("9.9.9", source(same).fetchUpdate()!!.version)
    assertEquals(listOf(LATEST, MANIFEST, "https://git.example.test/attachments/abc"), same.urls)
    val loop = FakeTransport { url ->
      if (url == LATEST) reply(200, releaseJson) else reply(302, "", location = MANIFEST)
    }
    try {
      source(loop).fetchUpdate()
      fail("应拒绝循环跳转")
    } catch (e: UpdateException) {
      assertTrue(e.message!!.contains("次数过多"))
    }
    // 同主机不同端口 / 带凭据的重定向：拒绝。
    for (loc in
        listOf(
            "https://git.example.test:8443/version.json",
            "https://user:pw@git.example.test/version.json",
        )) {
      val bad = FakeTransport { url ->
        if (url == LATEST) reply(200, releaseJson) else reply(302, "", location = loc)
      }
      try {
        source(bad).fetchUpdate()
        fail("应拒绝重定向 $loc")
      } catch (e: UpdateException) {
        assertTrue(e.message!!.contains("重定向到了其他地址"))
      }
    }
    // 显式写默认端口与不写端口等价：允许。
    val explicit = FakeTransport { url ->
      when {
        url == LATEST -> reply(200, releaseJson)
        url == MANIFEST -> reply(302, "", location = "https://git.example.test:443/attachments/abc")
        url.endsWith("/attachments/abc") -> reply(200, manifestJson)
        else -> reply(404, "")
      }
    }
    assertEquals("9.9.9", source(explicit).fetchUpdate()!!.version)
  }

  @Test
  fun checkTimesOutOnSlowDripResponse() = runBlocking {
    // 慢速滴流：每次读都成功但永远读不完——整体时限必须让它以失败收场，不能永久停在「检查中」。
    val drip =
        object : InputStream() {
          override fun read(): Int {
            Thread.sleep(5)
            return ' '.code
          }

          override fun read(b: ByteArray, off: Int, len: Int): Int {
            Thread.sleep(5)
            b[off] = ' '.code.toByte()
            return 1
          }
        }
    val transport = FakeTransport { url ->
      if (url == LATEST) UpdateHttpResponse(200, 100_000, drip) else reply(404, "")
    }
    val started = System.nanoTime()
    try {
      source(transport, checkTimeoutMs = 40L).fetchUpdate()
      fail("慢速滴流响应应超时")
    } catch (e: UpdateException) {
      assertTrue("应报响应超时：${e.message}", e.message!!.contains("超时"))
    }
    assertTrue("超时应在合理时间内触发", System.nanoTime() - started < 5_000_000_000L)
  }

  @Test
  fun downloadWritesFileVerifiesHashAndReportsProgress() = runBlocking {
    val payload = ByteArray(300_000) { (it % 251).toByte() }
    val sha = MessageDigest.getInstance("SHA-256").digest(payload).toHex()
    var disconnected = 0
    val transport = FakeTransport {
      UpdateHttpResponse(
          status = 200,
          contentLength = payload.size.toLong(),
          body = ByteArrayInputStream(payload),
          disconnectImpl = { disconnected++ },
      )
    }
    val dir = temp.newFolder("update")
    val dest = File(dir, FILE)
    val progress = mutableListOf<Pair<Long, Long>>()
    val info = UpdateInfo("9.9.9", 90909L, FILE, sha.uppercase(), "")
    source(transport).download(info, dest) { received, total -> progress += received to total }
    assertTrue(dest.readBytes().contentEquals(payload))
    assertEquals(1, dir.listFiles()!!.size) // 没有留下 .part
    assertEquals(1, disconnected)
    assertEquals(payload.size.toLong() to payload.size.toLong(), progress.last())
    assertTrue(progress.all { it.first <= payload.size && it.second == payload.size.toLong() })
  }

  @Test
  fun downloadFailuresLeaveNothingBehind() = runBlocking {
    val payload = "not the real package".toByteArray()
    val dir = temp.newFolder("update")
    val dest = File(dir, FILE)
    val badHash = UpdateInfo("9.9.9", 90909L, FILE, "00".repeat(32), "")
    val goodHash =
        UpdateInfo(
            "9.9.9",
            90909L,
            FILE,
            MessageDigest.getInstance("SHA-256").digest(payload).toHex(),
            "",
        )
    class Case(
        val name: String,
        val info: UpdateInfo,
        val respond: (String) -> UpdateHttpResponse,
        val want: String,
    )

    val cases =
        listOf(
            Case("哈希不符", badHash, { reply(200, String(payload)) }, "校验失败"),
            Case("服务端 404", goodHash, { reply(404, "") }, "HTTP 404"),
            Case(
                "声明超限",
                goodHash.copy(file = "huge.apk"),
                {
                  UpdateHttpResponse(
                      200,
                      HttpUpdateSource.MAX_PACKAGE_BYTES + 1,
                      ByteArrayInputStream(ByteArray(0)),
                  )
                },
                "大小上限",
            ),
            Case(
                "跨主机跳转",
                goodHash,
                { reply(302, "", location = "http://127.0.0.1/steal") },
                "重定向到了其他地址",
            ),
        )
    for (c in cases) {
      dest.writeBytes(byteArrayOf(9)) // 旧的下载结果也不保留
      val transport = FakeTransport { url -> c.respond(url) }
      try {
        source(transport).download(c.info, dest) { _, _ -> }
        fail("${c.name}：应失败")
      } catch (e: UpdateException) {
        assertTrue("${c.name}：${e.message}", e.message!!.contains(c.want))
      }
      assertEquals("${c.name}：不应留任何文件", 0, dir.listFiles()!!.size)
    }
  }

  @Test
  fun cancelDuringConnectLeavesNothingBehind() {
    // 建连（响应还没拿到、disconnect 无从下手）期间协程被取消：连接返回后什么都不写，响应被断开。
    val opened = CountDownLatch(1)
    val release = CountDownLatch(1)
    val disconnected = CountDownLatch(1)
    val transport = FakeTransport {
      opened.countDown()
      release.await(10, TimeUnit.SECONDS)
      UpdateHttpResponse(
          200,
          4,
          ByteArrayInputStream("data".toByteArray()),
          null,
      ) {
        disconnected.countDown()
      }
    }
    val dir = temp.newFolder("update")
    val dest = File(dir, FILE)
    val src = source(transport)
    val pending =
        CoroutineScope(Dispatchers.IO).async {
          runCatching {
            src.download(UpdateInfo("9.9.9", 90909, FILE, "ab".repeat(32), ""), dest) { _, _ -> }
          }
        }
    try {
      assertTrue(opened.await(10, TimeUnit.SECONDS))
      pending.cancel()
      release.countDown()
      val outcome = runBlocking { runCatching { withTimeout(10_000) { pending.await() } } }
      assertTrue("被取消的下载应以失败收场", outcome.isFailure)
      assertTrue("响应拿到后仍须断开", disconnected.await(10, TimeUnit.SECONDS))
      assertEquals("不得留下任何文件", 0, dir.listFiles()!!.size)
    } finally {
      release.countDown()
      pending.cancel()
    }
  }

  @Test
  fun cancelDisconnectsTheActiveResponseAndAbortsDownload() {
    val opened = CountDownLatch(1)
    val disconnected = CountDownLatch(1)
    val blocking =
        object : InputStream() {
          override fun read(): Int {
            opened.countDown()
            return try {
              // 一直阻塞到连接被断开（disconnect 后读会失败）。
              if (disconnected.await(10, TimeUnit.SECONDS)) -1 else throw IOException("timeout")
            } catch (e: InterruptedException) {
              throw IOException(e)
            }
          }
        }
    val transport = FakeTransport {
      UpdateHttpResponse(200, 1024, blocking, null) { disconnected.countDown() }
    }
    val dir = temp.newFolder("update")
    val dest = File(dir, FILE)
    val src = source(transport)
    // 用 async 接住结果：被取消的下载以失败收场是预期行为，不能让它变成无人处理的异常。
    val pending =
        CoroutineScope(Dispatchers.IO).async {
          runCatching {
            src.download(UpdateInfo("9.9.9", 90909, FILE, "ab".repeat(32), ""), dest) { _, _ -> }
          }
        }
    try {
      assertTrue(opened.await(10, TimeUnit.SECONDS))
      src.cancelDownload()
      assertTrue(disconnected.await(10, TimeUnit.SECONDS))
      val outcome = runBlocking { withTimeout(10_000) { pending.await() } }
      assertTrue("取消后的下载应以失败收场", outcome.isFailure)
      assertTrue(outcome.exceptionOrNull() is UpdateException)
      assertEquals(0, dir.listFiles()!!.size)
    } finally {
      pending.cancel()
    }
  }
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
