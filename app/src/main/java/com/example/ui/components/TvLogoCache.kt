package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

internal class TvLogoCache(context: Context) {

  private data class CachedLogo(val mimeType: String, val bytes: ByteArray)

  private val logoDir = File(context.applicationContext.filesDir, "tv_logos").apply { mkdirs() }
  private val knownUrls = ConcurrentHashMap.newKeySet<String>()
  private val inFlight = ConcurrentHashMap<String, CompletableFuture<CachedLogo?>>()

  private val memoryCache =
    object : LruCache<String, CachedLogo>(16 * 1024 * 1024) {
      override fun sizeOf(key: String, value: CachedLogo): Int = value.bytes.size.coerceAtLeast(1)
    }

  private val executor =
    Executors.newFixedThreadPool(8) { r ->
      Thread(r, "rr-tv-logo").apply { isDaemon = true }
    }

  private val client =
    OkHttpClient.Builder()
      .dispatcher(
        Dispatcher(executor).apply {
          maxRequests = 24
          maxRequestsPerHost = 6
        },
      )
      .connectionPool(ConnectionPool(12, 60, TimeUnit.SECONDS))
      .connectTimeout(4, TimeUnit.SECONDS)
      .readTimeout(5, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .build()

  @Volatile private var released = false

  fun preloadFromJson(urlsJson: String) {
    if (released) return
    val urls =
      runCatching {
        val arr = JSONArray(urlsJson)
        buildList(arr.length()) {
          for (i in 0 until arr.length()) {
            val u = arr.optString(i, "").trim()
            if (isHttpUrl(u)) add(u)
          }
        }
      }.getOrNull() ?: return

    for (u in urls) {
      knownUrls.add(u)
    }

    // Queue background downloads for any logo not yet cached on disk/memory
    for (u in urls) {
      if (released) break
      if (memoryCache.get(u) != null || readFromDisk(u) != null) continue
      enqueueFetch(u)
    }

    executor.execute {
      pruneDiskCacheIfNeeded()
    }
  }

  fun interceptRequest(url: String): WebResourceResponse? {
    if (released || !isHttpUrl(url)) return null
    val isRegistered = knownUrls.contains(url)
    if (!isRegistered) return null

    memoryCache.get(url)?.let { return toWebResourceResponse(it) }
    readFromDisk(url)?.let { cached ->
      memoryCache.put(url, cached)
      return toWebResourceResponse(cached)
    }

    val logo =
      try {
        enqueueFetch(url).get(4500, TimeUnit.MILLISECONDS)
      } catch (_: Exception) {
        null
      }
    return logo?.let { toWebResourceResponse(it) }
  }

  fun clearAll() {
    knownUrls.clear()
    memoryCache.evictAll()
    inFlight.values.forEach { it.cancel(true) }
    inFlight.clear()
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

  private fun enqueueFetch(url: String): CompletableFuture<CachedLogo?> {
    inFlight[url]?.let { return it }
    val promise = CompletableFuture<CachedLogo?>()
    val existing = inFlight.putIfAbsent(url, promise)
    if (existing != null) return existing

    executor.execute {
      var result: CachedLogo? = null
      try {
        if (!released) {
          result =
            memoryCache.get(url)
              ?: readFromDisk(url)?.also { memoryCache.put(url, it) }
              ?: downloadAndCache(url)
        }
      } catch (_: Exception) {
        result = null
      } finally {
        promise.complete(result)
        inFlight.remove(url, promise)
      }
    }
    return promise
  }

  private fun downloadAndCache(url: String): CachedLogo? {
    val req =
      Request.Builder()
        .url(url)
        .header("User-Agent", "Mozilla/5.0 (Linux; Android 11; Android TV) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36")
        .header("Accept", "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8")
        .get()
        .build()

    return client.newCall(req).execute().use { resp ->
      if (!resp.isSuccessful) return null
      val body = resp.body ?: return null
      val rawBytes = body.bytes()
      if (rawBytes.isEmpty() || rawBytes.size > MAX_SINGLE_DOWNLOAD_BYTES) return null

      val headerMime = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
      val mime = resolveImageMime(headerMime, url, rawBytes) ?: return null
      val optimized = optimizeOversizedRaster(rawBytes, mime)
      val cached = CachedLogo(optimized.first, optimized.second)
      memoryCache.put(url, cached)
      writeToDisk(url, cached)
      cached
    }
  }

  private fun optimizeOversizedRaster(bytes: ByteArray, mime: String): Pair<String, ByteArray> {
    if (bytes.size <= 180_000 || mime == "image/svg+xml" || mime == "image/gif") {
      return mime to bytes
    }
    return try {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
      val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
      if (maxDim <= 256 || maxDim <= 0) return mime to bytes

      var sample = 1
      while (maxDim / (sample * 2) >= 256) {
        sample *= 2
      }
      val opts = BitmapFactory.Options().apply { inSampleSize = sample }
      val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return mime to bytes
      val out = ByteArrayOutputStream()
      bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
      bmp.recycle()
      val compressed = out.toByteArray()
      if (compressed.isNotEmpty() && compressed.size < bytes.size) {
        "image/png" to compressed
      } else {
        mime to bytes
      }
    } catch (_: Exception) {
      mime to bytes
    }
  }

  private fun readFromDisk(url: String): CachedLogo? {
    val key = sha256(url)
    val metaFile = File(logoDir, "$key.meta")
    val dataFile = File(logoDir, "$key.bin")
    if (!metaFile.exists() || !dataFile.exists()) return null
    return try {
      val mime = metaFile.readText().trim().ifEmpty { "image/png" }
      val bytes = dataFile.readBytes()
      if (bytes.isEmpty()) null else CachedLogo(mime, bytes)
    } catch (_: Exception) {
      null
    }
  }

  private fun writeToDisk(url: String, logo: CachedLogo) {
    val key = sha256(url)
    runCatching {
      File(logoDir, "$key.meta").writeText(logo.mimeType)
      File(logoDir, "$key.bin").writeBytes(logo.bytes)
    }
  }

  private fun pruneDiskCacheIfNeeded() {
    val files = logoDir.listFiles()?.toList() ?: return
    var total = files.sumOf { it.length() }
    if (total <= MAX_DISK_BYTES) return
    val sorted = files.sortedBy { it.lastModified() }
    for (f in sorted) {
      if (total <= TARGET_DISK_BYTES) break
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
    return digest.joinToString("") { "%02x".format(it) }
  }

  companion object {
    private const val MAX_DISK_BYTES = 24L * 1024L * 1024L
    private const val TARGET_DISK_BYTES = 16L * 1024L * 1024L
    private const val MAX_SINGLE_DOWNLOAD_BYTES = 4 * 1024 * 1024
  }
}
