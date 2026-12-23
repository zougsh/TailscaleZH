// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.update

import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** 升级流程自身的失败（带可直接展示的中文原因）；与网络层的其他 IOException 区分开。 */
class UpdateException(message: String) : IOException(message)

/** 一次 HTTP 响应：状态码、Content-Length（未声明为 -1）、重定向目标、响应体流。[disconnect] 中止底层连接， 会打断正在进行的读取（用于取消下载）。 */
class UpdateHttpResponse(
    val status: Int,
    val contentLength: Long,
    val body: InputStream,
    val location: String? = null,
    private val disconnectImpl: () -> Unit = {},
) {
  fun disconnect() = disconnectImpl()

  /** 关闭响应体并断开连接；异常路径也保证不占着流/连接。 */
  fun close() {
    runCatching { body.close() }
    disconnect()
  }
}

/** 传输层抽象：生产走 [urlConnectionTransport]，测试注入假实现。 */
fun interface UpdateTransport {
  @Throws(IOException::class) fun open(url: String, userAgent: String): UpdateHttpResponse
}

/**
 * 升级源：查新版本、下载安装包。
 *
 * 升级源是只放编译产物的公开分发仓（每个版本一个 release，tag vX.Y.Z，附件含各端安装包与 `version.json` 清单）。检查 =
 * `/api/v1/repos/<owner>/<repo>/releases/latest` 取 tag 与资产名，再用同一 host 拼
 * `/<owner>/<repo>/releases/download/<tag>/version.json`——不信任服务端回显的下载域名；重定向只许留在 同一 scheme+host。完整性靠
 * HTTPS + 文件哈希，来源真实性靠系统安装器强制「同签名才能覆盖安装」。
 */
interface UpdateSource {
  /** 查一次新版本；没有比当前更新的版本返回 null；网络/清单问题抛异常。 */
  suspend fun fetchUpdate(): UpdateInfo?

  /**
   * 下载到 [dest]：先写 `.part`、边写边算 SHA-256，与清单哈希一致才改名；任何失败都删掉半成品。 [onProgress] 在 IO 线程回调（已收字节, 总字节或
   * -1）。
   */
  suspend fun download(
      info: UpdateInfo,
      dest: File,
      onProgress: (received: Long, total: Long) -> Unit,
  )

  /** 中止进行中的下载（没有下载时无操作）。 */
  fun cancelDownload()
}

class HttpUpdateSource(
    private val base: String,
    private val owner: String,
    private val repo: String,
    private val currentVersion: String,
    private val currentVersionCode: Long,
    private val userAgent: String,
    private val transport: UpdateTransport = UpdateTransport(::urlConnectionTransport),
    private val checkTimeoutMs: Long = CHECK_TIMEOUT_MS,
) : UpdateSource {
  private val json = Json { ignoreUnknownKeys = true }
  private val baseHost: String
  private val baseProtocol: String
  private val basePort: Int

  init {
    val uri = URL(base.trimEnd('/'))
    require(uri.protocol == "https" && uri.host != null) { "升级源只接受 HTTPS 域名" }
    require(uri.path.isNullOrEmpty() && uri.query == null && uri.userInfo == null) {
      "升级源根地址不能带路径、参数或凭据"
    }
    baseHost = uri.host
    baseProtocol = uri.protocol
    basePort = effectivePort(uri)
  }

  // 每次下载/检查分配代次：新操作会顶掉旧操作登记的响应，旧操作的登记/清理不得影响新操作。
  private val lock = Any()
  private var opSeq = 0L
  private var latestGen = 0L
  private var active: UpdateHttpResponse? = null

  private fun beginOp(): Long {
    val prev: UpdateHttpResponse?
    val gen: Long
    synchronized(lock) {
      gen = ++opSeq
      latestGen = gen
      prev = active
      active = null
    }
    // 新操作开始意味着旧操作已作废：断开它的响应，让阻塞中的旧读取尽快退出。
    prev?.disconnect()
    return gen
  }

  private fun registerActive(gen: Long, reply: UpdateHttpResponse) {
    synchronized(lock) { if (gen == latestGen) active = reply }
  }

  private fun clearActive(reply: UpdateHttpResponse) {
    synchronized(lock) { if (active === reply) active = null }
  }

  override suspend fun fetchUpdate(): UpdateInfo? =
      withContext(Dispatchers.IO) {
        val gen = beginOp()
        val deadline = System.nanoTime() + checkTimeoutMs * 1_000_000L
        val release =
            json.decodeFromString<UpdateRelease>(
                getText(releaseApiUrl(), MAX_RELEASE_BYTES, gen, deadline)
            )
        val tag = release.tagName
        require(tag.startsWith("v") && UpdateVersions.parse(tag.removePrefix("v")) != null) {
          "最新发行的标签不是 vX.Y.Z 形式"
        }
        val manifest =
            json.decodeFromString<UpdateManifest>(
                getText(assetUrl(tag, MANIFEST_NAME), MAX_MANIFEST_BYTES, gen, deadline)
            )
        UpdateManifestParser.validate(release, manifest, currentVersion, currentVersionCode)
      }

  override suspend fun download(
      info: UpdateInfo,
      dest: File,
      onProgress: (received: Long, total: Long) -> Unit,
  ) =
      withContext(Dispatchers.IO) {
        val gen = beginOp()
        val deadline = System.nanoTime() + DOWNLOAD_TIMEOUT_MS * 1_000_000L
        // 旧的下载结果与半成品一开始就清掉：之后无论在哪一步失败（含取不到响应），目录里都不会留下旧文件。
        val dir = dest.absoluteFile.parentFile
        dir?.mkdirs()
        // 每次下载用独立的半成品名：取消后立刻重试时，上一个的收尾不会误删这一次的半成品。
        val part = File(dir, dest.name + "." + System.nanoTime() + ".part")
        dest.delete()
        val reply = openFollowingRedirects(assetUrl("v" + info.version, info.file), gen)
        var renamed = false
        try {
          // 建连期间若协程已被取消（用户取消后立刻重试）：不碰任何文件，直接收尾（响应仍要断开）。
          currentCoroutineContext().ensureActive()
          if (reply.status != HTTP_OK) throw UpdateException("HTTP ${reply.status}")
          if (reply.contentLength > MAX_PACKAGE_BYTES) throw UpdateException("安装包超过大小上限")
          val digest = MessageDigest.getInstance("SHA-256")
          var received = 0L
          var lastReport = System.nanoTime()
          try {
            FileOutputStream(part).use { output ->
              reply.body.use { input ->
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                  currentCoroutineContext().ensureActive()
                  if (System.nanoTime() - deadline > 0) throw UpdateException("下载超时")
                  val n = input.read(buffer)
                  if (n < 0) break
                  output.write(buffer, 0, n)
                  digest.update(buffer, 0, n)
                  received += n
                  if (received > MAX_PACKAGE_BYTES) throw UpdateException("安装包超过大小上限")
                  val now = System.nanoTime()
                  if (now - lastReport >= PROGRESS_INTERVAL_NS) {
                    lastReport = now
                    onProgress(received, reply.contentLength)
                  }
                }
              }
            }
            // 读完后、改名落盘前再确认没被取消/超时：被作废的下载不得把结果交给新尝试。
            currentCoroutineContext().ensureActive()
            if (System.nanoTime() - deadline > 0) throw UpdateException("下载超时")
            val actual = digest.digest().toHex()
            if (!actual.equals(info.sha256, ignoreCase = true)) {
              throw UpdateException("校验失败（下载不完整或文件被改动）")
            }
            if (!part.renameTo(dest)) throw UpdateException("无法保存安装包")
            renamed = true
            onProgress(received, received)
          } finally {
            if (!renamed) part.delete()
          }
        } finally {
          reply.close()
          clearActive(reply)
        }
      }

  override fun cancelDownload() {
    val current = synchronized(lock) { active }
    current?.disconnect()
  }

  private fun releaseApiUrl(): String = "$base/api/v1/repos/$owner/$repo/releases/latest"

  private fun assetUrl(tag: String, file: String): String =
      "$base/$owner/$repo/releases/download/${java.net.URLEncoder.encode(tag, "UTF-8")}/${java.net.URLEncoder.encode(file, "UTF-8")}"

  /** 逐跳跟随重定向（相对地址按当前地址解析），只许留在同一 scheme+host+port 且不带凭据，最多 [MAX_REDIRECTS] 跳。 */
  private fun openFollowingRedirects(url: String, gen: Long): UpdateHttpResponse {
    var current = url
    var hops = 0
    while (true) {
      val reply = transport.open(current, userAgent)
      if (reply.status == HTTP_OK) {
        registerActive(gen, reply)
        return reply
      }
      val isRedirect = reply.status in REDIRECT_STATUSES
      val location = reply.location
      reply.disconnect()
      if (!isRedirect) throw UpdateException("HTTP ${reply.status}")
      if (location == null || hops >= MAX_REDIRECTS) throw UpdateException("重定向缺少目标或次数过多")
      val next = URL(URL(current), location)
      if (
          next.protocol != baseProtocol ||
              next.host != baseHost ||
              effectivePort(next) != basePort ||
              next.userInfo != null
      ) {
        throw UpdateException("升级源重定向到了其他地址")
      }
      current = next.toString()
      hops++
    }
  }

  private fun getText(url: String, maxBytes: Int, gen: Long, deadlineNanos: Long): String {
    val reply = openFollowingRedirects(url, gen)
    try {
      if (reply.status != HTTP_OK) throw UpdateException("HTTP ${reply.status}")
      if (reply.contentLength > maxBytes) throw UpdateException("响应超过大小上限")
      val bytes =
          reply.body.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
              if (System.nanoTime() - deadlineNanos > 0) throw UpdateException("响应超时")
              val n = input.read(buffer)
              if (n < 0) break
              if (out.size() + n > maxBytes) throw UpdateException("响应超过大小上限")
              out.write(buffer, 0, n)
            }
            out.toByteArray()
          }
      return String(bytes, Charsets.UTF_8)
    } finally {
      reply.close()
      clearActive(reply)
    }
  }

  companion object {
    const val HTTP_OK = 200
    const val MAX_RELEASE_BYTES = 1 shl 20
    const val MAX_MANIFEST_BYTES = 64 shl 10
    const val MAX_PACKAGE_BYTES = 200L shl 20
    const val MAX_REDIRECTS = 5
    const val CONNECT_TIMEOUT_MS = 15_000
    const val READ_TIMEOUT_MS = 30_000

    /** 一次检查（latest + 清单）的整体时限：防慢速滴流服务器把「检查中」拖到永久。 */
    const val CHECK_TIMEOUT_MS = 45_000L

    /** 整个下载的整体时限（与 VM 的下载任务生命周期一致；单次读另有 READ_TIMEOUT_MS）。 */
    const val DOWNLOAD_TIMEOUT_MS = 10 * 60 * 1000L
    private const val BUFFER_BYTES = 64 * 1024
    private const val PROGRESS_INTERVAL_NS = 250_000_000L
    private val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
    private const val MANIFEST_NAME = "version.json"
  }
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

private fun effectivePort(u: URL): Int = if (u.port != -1) u.port else u.defaultPort

/** 生产升级源：自建 Gitea 上只放编译产物的公开分发仓。 */
object UpdateSourceConfig {
  const val BASE_URL = "https://git.1taxchina.com"
  const val OWNER = "zougsh"
  const val REPO = "tailscalezh-public"

  /** 按应用版本构造生产升级源（JVM 可测：构造即校验地址合法）。 */
  fun create(version: String, versionCode: Long): UpdateSource =
      HttpUpdateSource(
          base = BASE_URL,
          owner = OWNER,
          repo = REPO,
          currentVersion = version,
          currentVersionCode = versionCode,
          userAgent = "TailscaleZH/$version (Android)",
      )
}

/** 真实传输：HttpURLConnection，不自动跟随重定向（由调用方逐跳校验并计数）。 */
fun urlConnectionTransport(url: String, userAgent: String): UpdateHttpResponse {
  val conn = URL(url).openConnection() as HttpURLConnection
  try {
    conn.connectTimeout = HttpUpdateSource.CONNECT_TIMEOUT_MS
    conn.readTimeout = HttpUpdateSource.READ_TIMEOUT_MS
    conn.instanceFollowRedirects = false
    conn.setRequestProperty("User-Agent", userAgent)
    conn.setRequestProperty("Accept", "application/json, application/octet-stream")
    val status = conn.responseCode
    val length = conn.contentLengthLong
    val body: InputStream =
        if (status == HttpURLConnection.HTTP_OK) conn.inputStream
        else ByteArrayInputStream(ByteArray(0))
    return UpdateHttpResponse(
        status = status,
        contentLength = length,
        body = body,
        location = conn.getHeaderField("Location"),
        disconnectImpl = { conn.disconnect() },
    )
  } catch (e: Exception) {
    conn.disconnect()
    throw e
  }
}
