package com.example.ui.components

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Process
import android.util.LruCache
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

internal class TvLogoCache(context: Context) {

  private data class CachedLogo(val mimeType: String, val bytes: ByteArray)

  private val appContext = context.applicationContext
  private val isLowRam: Boolean
  private val maxMemBytes: Int
  private val maxDiskBytes: Long
  private val targetDiskBytes: Long
  private val maxLogoDimPx: Int
  private val poolSize: Int

  init {
    val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memClassMb = am?.memoryClass ?: 64
    isLowRam = (am?.isLowRamDevice == true) || memClassMb <= 128
    maxMemBytes = if (isLowRam) 3 * 1024 * 1024 else 6 * 1024 * 1024
    maxDiskBytes = if (isLowRam) 6L * 1024L * 1024L else 10L * 1024L * 1024L
    targetDiskBytes = if (isLowRam) 4L * 1024L * 1024L else 7L * 1024L * 1024L
    maxLogoDimPx = if (isLowRam) 128 else 160
    poolSize = if (isLowRam) 5 else 8
  }

  private class PriorityTask(
    val priority: Int,
    val seq: Long,
    private val action: () -> Unit,
  ) : Runnable, Comparable<PriorityTask> {
    override fun run() = action()
    override fun compareTo(other: PriorityTask): Int {
      val p = priority.compareTo(other.priority)
      return if (p != 0) p else seq.compareTo(other.seq)
    }
  }

  private val taskSeq = AtomicLong(0L)
  private val legacyDir = File(appContext.filesDir, "tv_logos")
  private val logoDir = File(appContext.filesDir, "tv_logos_v2").apply { mkdirs() }
  private val knownUrls = ConcurrentHashMap.newKeySet<String>()
  private val inFlight = ConcurrentHashMap<String, CompletableFuture<CachedLogo?>>()

  private val memoryCache =
    object : LruCache<String, CachedLogo>(maxMemBytes) {
      override fun sizeOf(key: String, value: CachedLogo): Int = value.bytes.size.coerceAtLeast(1)
    }

  private val executor =
    ThreadPoolExecutor(
      poolSize,
      poolSize,
      30L,
      TimeUnit.SECONDS,
      PriorityBlockingQueue<Runnable>(),
    ) { r ->
      Thread {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        r.run()
      }.apply {
        name = "rr-tv-logo"
        isDaemon = true
      }
    }

  private val client =
    OkHttpClient.Builder()
      .dispatcher(
        Dispatcher().apply {
          maxRequests = if (isLowRam) 8 else 16
          maxRequestsPerHost = if (isLowRam) 4 else 6
        },
      )
      .connectionPool(ConnectionPool(8, 60, TimeUnit.SECONDS))
      .connectTimeout(4, TimeUnit.SECONDS)
      .readTimeout(5, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .build()

  @Volatile private var released = false

  init {
    executor.execute {
      if (legacyDir.exists()) {
        runCatching { legacyDir.deleteRecursively() }
      }
      pruneDiskCacheIfNeeded()
    }
  }

  fun preloadFromJson(urlsJson: String) {
    if (released || executor.isShutdown) return
    safeExecute(PRIORITY_PRELOAD) {
      if (released) return@safeExecute
      val urls =
        runCatching {
          val arr = JSONArray(urlsJson)
          buildList(arr.length()) {
            for (i in 0 until arr.length()) {
              val u = arr.optString(i, "").trim()
              if (isHttpUrl(u)) add(u)
            }
          }
        }.getOrNull() ?: return@safeExecute

      for (u in urls) {
        knownUrls.add(u)
      }

      // Warm only the top visible screenful so background preload never chokes live on-demand logos.
      val preloadLimit = if (isLowRam) 24 else 36
      var queued = 0
      for (u in urls) {
        if (released || queued >= preloadLimit) break
        if (memoryCache.get(u) != null || diskFileFor(u).exists()) continue
        enqueueFetch(u, PRIORITY_PRELOAD)
        queued++
      }

      pruneDiskCacheIfNeeded()
    }
  }

  fun interceptRequest(url: String): WebResourceResponse? {
    if (released || !isHttpUrl(url)) return null
    if (!knownUrls.contains(url)) return null

    memoryCache.get(url)?.let { return toWebResourceResponse(it) }
    readFromDisk(url)?.let { cached ->
      memoryCache.put(url, cached)
      return toWebResourceResponse(cached)
    }

    val logo =
      try {
        enqueueFetch(url, PRIORITY_ONDEMAND).get(3800, TimeUnit.MILLISECONDS)
      } catch (_: Throwable) {
        null
      }
    return logo?.let { toWebResourceResponse(it) }
  }

  fun clearAll() {
    knownUrls.clear()
    memoryCache.evictAll()
    inFlight.values.forEach { it.cancel(true) }
    inFlight.clear()
    runCatching { legacyDir.deleteRecursively() }
    runCatching { logoDir.deleteRecursively() }
    runCatching { logoDir.mkdirs() }
  }

  fun release() {
    released = true
    inFlight.values.forEach { it.cancel(true) }
    inFlight.clear()
    executor.shutdownNow()
    runCatching {
      client.dispatcher.executorService.shutdown()
      client.connectionPool.evictAll()
    }
  }

  private fun safeExecute(priority: Int = PRIORITY_PRELOAD, task: () -> Unit) {
    if (released || executor.isShutdown) return
    try {
      executor.execute(PriorityTask(priority, taskSeq.incrementAndGet(), task))
    } catch (_: Throwable) {
      // Ignore submissions racing with release().
    }
  }

  private fun enqueueFetch(url: String, priority: Int = PRIORITY_ONDEMAND): CompletableFuture<CachedLogo?> {
    inFlight[url]?.let { return it }
    val promise = CompletableFuture<CachedLogo?>()
    if (released || executor.isShutdown) {
      promise.complete(null)
      return promise
    }
    val existing = inFlight.putIfAbsent(url, promise)
    if (existing != null) return existing

    try {
      executor.execute(
        PriorityTask(priority, taskSeq.incrementAndGet()) {
          var result: CachedLogo? = null
          try {
            if (!released) {
              result =
                memoryCache.get(url)
                  ?: readFromDisk(url)?.also { memoryCache.put(url, it) }
                  ?: downloadAndCache(url)
            }
          } catch (_: Throwable) {
            result = null
          } finally {
            promise.complete(result)
            inFlight.remove(url, promise)
          }
        },
      )
    } catch (_: Throwable) {
      promise.complete(null)
      inFlight.remove(url, promise)
    }
    return promise
  }

  private fun downloadAndCache(url: String): CachedLogo? {
    val req =
      Request.Builder()
        .url(url)
        .header(
          "User-Agent",
          "Mozilla/5.0 (Linux; Android 11; Android TV) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36",
        )
        .header("Accept", "image/webp,image/png,image/jpeg,image/svg+xml,image/*,*/*;q=0.8")
        .get()
        .build()

    return try {
      client.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return null
        val body = resp.body ?: return null
        val contentLen = body.contentLength()
        if (contentLen > MAX_SINGLE_DOWNLOAD_BYTES) return null
        val rawBytes = readBoundedBytes(body.byteStream(), MAX_SINGLE_DOWNLOAD_BYTES) ?: return null
        if (rawBytes.isEmpty()) return null

        val headerMime = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
        val mime = resolveImageMime(headerMime, url, rawBytes) ?: return null
        val optimized = downscaleRasterIfNeeded(rawBytes, mime)
        val cached = CachedLogo(optimized.first, optimized.second)
        memoryCache.put(url, cached)
        safeExecute(PRIORITY_PRELOAD) { writeToDisk(url, cached) }
        cached
      }
    } catch (_: Throwable) {
      null
    }
  }

  private fun readBoundedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (true) {
      val read = input.read(buf)
      if (read <= 0) break
      total += read
      if (total > maxBytes) return null
      out.write(buf, 0, read)
    }
    return out.toByteArray()
  }

  private fun downscaleRasterIfNeeded(bytes: ByteArray, mime: String): Pair<String, ByteArray> {
    if (mime == "image/svg+xml" || mime == "image/gif") {
      return mime to bytes
    }
    return try {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
      val w = bounds.outWidth
      val h = bounds.outHeight
      val maxDim = maxOf(w, h)
      if (maxDim <= 0 || (maxDim <= maxLogoDimPx && bytes.size <= 48_000)) {
        return mime to bytes
      }

      var sample = 1
      while (maxDim / (sample * 2) >= maxLogoDimPx) {
        sample *= 2
      }
      val opts =
        BitmapFactory.Options().apply {
          inSampleSize = sample
          inPreferredConfig = Bitmap.Config.ARGB_8888
        }
      val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return mime to bytes
      val scaled =
        if (maxOf(decoded.width, decoded.height) > maxLogoDimPx) {
          val scale = maxLogoDimPx.toFloat() / maxOf(decoded.width, decoded.height).toFloat()
          val nw = (decoded.width * scale).toInt().coerceAtLeast(1)
          val nh = (decoded.height * scale).toInt().coerceAtLeast(1)
          Bitmap.createScaledBitmap(decoded, nw, nh, true).also {
            if (it !== decoded) decoded.recycle()
          }
        } else {
          decoded
        }
      val out = ByteArrayOutputStream()
      val hasAlpha = scaled.hasAlpha()
      val useWebp = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R
      val outMime =
        when {
          useWebp -> {
            scaled.compress(Bitmap.CompressFormat.WEBP_LOSSY, 82, out)
            "image/webp"
          }
          hasAlpha -> {
            scaled.compress(Bitmap.CompressFormat.PNG, 85, out)
            "image/png"
          }
          else -> {
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
            "image/jpeg"
          }
        }
      scaled.recycle()
      val compressed = out.toByteArray()
      if (compressed.isNotEmpty() && compressed.size < bytes.size) {
        outMime to compressed
      } else {
        mime to bytes
      }
    } catch (_: Throwable) {
      mime to bytes
    }
  }

  private fun diskFileFor(url: String): File = File(logoDir, "${sha256(url)}.lg")

  private fun readFromDisk(url: String): CachedLogo? {
    val file = diskFileFor(url)
    if (!file.exists()) return null
    return try {
      val all = file.readBytes()
      if (all.size < 2) return null
      val mime =
        when (all[0].toInt()) {
          1 -> "image/png"
          2 -> "image/webp"
          3 -> "image/jpeg"
          4 -> "image/gif"
          5 -> "image/svg+xml"
          else -> "image/png"
        }
      val data = all.copyOfRange(1, all.size)
      CachedLogo(mime, data)
    } catch (_: Exception) {
      null
    }
  }

  private fun writeToDisk(url: String, logo: CachedLogo) {
    runCatching {
      val tag: Byte =
        when (logo.mimeType) {
          "image/png" -> 1
          "image/webp" -> 2
          "image/jpeg" -> 3
          "image/gif" -> 4
          "image/svg+xml" -> 5
          else -> 1
        }
      val payload = ByteArray(logo.bytes.size + 1)
      payload[0] = tag
      System.arraycopy(logo.bytes, 0, payload, 1, logo.bytes.size)
      diskFileFor(url).writeBytes(payload)
    }
  }

  private fun pruneDiskCacheIfNeeded() {
    val files = logoDir.listFiles()?.toList() ?: return
    var total = files.sumOf { it.length() }
    if (total <= maxDiskBytes) return
    val sorted = files.sortedBy { it.lastModified() }
    for (f in sorted) {
      if (total <= targetDiskBytes) break
      val len = f.length()
      if (f.delete()) total -= len
    }
  }

  private fun toWebResourceResponse(logo: CachedLogo): WebResourceResponse =
    WebResourceResponse(
      logo.mimeType,
      null,
      200,
      "OK",
      mapOf(
        "Access-Control-Allow-Origin" to "*",
        "Cache-Control" to "public, max-age=604800",
      ),
      ByteArrayInputStream(logo.bytes),
    )

  private fun resolveImageMime(headerMime: String?, url: String, bytes: ByteArray): String? {
    if (headerMime != null && headerMime.startsWith("image/")) {
      return headerMime
    }
    if (headerMime != null && (headerMime.startsWith("text/html") || headerMime.contains("json"))) {
      return null
    }
    val cleanUrl = url.substringBefore('?').substringBefore('#').lowercase()
    return when {
      cleanUrl.endsWith(".png") -> "image/png"
      cleanUrl.endsWith(".webp") -> "image/webp"
      cleanUrl.endsWith(".svg") -> "image/svg+xml"
      cleanUrl.endsWith(".gif") -> "image/gif"
      cleanUrl.endsWith(".jpg") || cleanUrl.endsWith(".jpeg") -> "image/jpeg"
      cleanUrl.endsWith(".ico") -> "image/x-icon"
      bytes.size >= 4 &&
        bytes[0] == 0x89.toByte() &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte() -> "image/png"
      bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() &&
        bytes[2] == 0xFF.toByte() -> "image/jpeg"
      else -> "image/png"
    }
  }

  private fun isHttpUrl(url: String): Boolean =
    url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

  private fun sha256(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
    return digest.take(16).joinToString("") { "%02x".format(it) }
  }

  companion object {
    private const val PRIORITY_ONDEMAND = 0
    private const val PRIORITY_PRELOAD = 1
    private const val MAX_SINGLE_DOWNLOAD_BYTES = 2 * 1024 * 1024
  }
}
