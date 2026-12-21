package com.example.ui.components

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Process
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
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

internal class TvLogoCache(context: Context) {

  private data class CachedLogo(val mimeType: String, val bytes: ByteArray)

  private val appContext = context.applicationContext
  private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val isLowRam: Boolean
  private val maxMemBytes: Int
  private val maxDiskBytes: Long
  private val targetDiskBytes: Long
  private val maxLogoDimPx: Int
  private val onDemandPoolSize: Int
  private val bulkPoolSize: Int

  init {
    val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memClassMb = am?.memoryClass ?: 64
    isLowRam = (am?.isLowRamDevice == true) || memClassMb <= 128
    maxMemBytes = if (isLowRam) 3 * 1024 * 1024 else 6 * 1024 * 1024
    // Compact WebP 80-96px logos average ~2-4 KB each (~3 MB for 1,000 unique channels).
    maxDiskBytes = if (isLowRam) 5L * 1024L * 1024L else 9L * 1024L * 1024L
    targetDiskBytes = if (isLowRam) 3_500_000L else 6_500_000L
    maxLogoDimPx = if (isLowRam) 80 else 96
    onDemandPoolSize = if (isLowRam) 4 else 6
    bulkPoolSize = if (isLowRam) 2 else 3
  }

  private val legacyDir = File(appContext.filesDir, "tv_logos")
  private val legacyDirV2 = File(appContext.filesDir, "tv_logos_v2")
  private val logoDir = File(appContext.filesDir, "tv_logos_v3").apply { mkdirs() }
  private val knownUrls = ConcurrentHashMap.newKeySet<String>()
  private val inFlight = ConcurrentHashMap<String, CompletableFuture<CachedLogo?>>()
  private val bulkSyncGen = AtomicInteger(0)
  @Volatile private var lastRegisteredSig: String = ""

  private val memoryCache =
    object : LruCache<String, CachedLogo>(maxMemBytes) {
      override fun sizeOf(key: String, value: CachedLogo): Int = value.bytes.size.coerceAtLeast(1)
    }

  // Dedicated high-priority pool for visible on-screen logos so they never starve behind bulk sync.
  private val onDemandExecutor =
    Executors.newFixedThreadPool(onDemandPoolSize) { r ->
      Thread {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
        r.run()
      }.apply {
        name = "rr-logo-ui"
        isDaemon = true
      }
    }

  // Separate low-priority background pool to warm all missing logos of the active M3U once.
  private val bulkExecutor =
    Executors.newFixedThreadPool(bulkPoolSize) { r ->
      Thread {
        Process.setThreadPriority(Process.THREAD_PRIORITY_LOWEST)
        r.run()
      }.apply {
        name = "rr-logo-bg"
        isDaemon = true
      }
    }

  // Dedicated tiny coordinator thread for parsing JSON, pruning orphans, and scheduling bulk work.
  private val coordExecutor =
    Executors.newSingleThreadExecutor { r ->
      Thread {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        r.run()
      }.apply {
        name = "rr-logo-coord"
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
      .readTimeout(6, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .build()

  @Volatile private var released = false

  init {
    safeExec(coordExecutor) {
      if (legacyDir.exists()) runCatching { legacyDir.deleteRecursively() }
      if (legacyDirV2.exists()) runCatching { legacyDirV2.deleteRecursively() }
      pruneDiskCacheIfNeeded()
    }
  }

  /**
   * Registers ALL unique logo URLs from the active M3U playlist, prunes orphaned logo files from
   * previous playlists when the playlist changes, and downloads all missing logos once in the
   * background at low priority.
   */
  fun syncPlaylistLogos(playlistSig: String, urlsJson: String) {
    if (released) return
    val gen = bulkSyncGen.incrementAndGet()
    safeExec(coordExecutor) {
      if (released || gen != bulkSyncGen.get()) return@safeExec
      val urls =
        runCatching {
          val arr = JSONArray(urlsJson)
          val seen = LinkedHashSet<String>(arr.length())
          for (i in 0 until arr.length()) {
            val u = arr.optString(i, "").trim()
            if (isHttpUrl(u)) seen.add(u)
          }
          seen.toList()
        }.getOrNull() ?: return@safeExec

      if (urls.isEmpty()) return@safeExec

      // Keep knownUrls aligned with the active M3U so interceptRequest serves 100% of channels.
      val nextKnown = HashSet<String>(urls.size)
      nextKnown.addAll(urls)
      knownUrls.clear()
      knownUrls.addAll(nextKnown)

      val cleanSig = playlistSig.ifBlank { computeListSig(urls) }
      val prevSyncedSig = prefs.getString(KEY_SYNCED_SIG, "").orEmpty()
      val isNewPlaylist = prevSyncedSig.isNotEmpty() && prevSyncedSig != cleanSig

      if (isNewPlaylist || (lastRegisteredSig.isNotEmpty() && lastRegisteredSig != cleanSig)) {
        // Delete orphaned logos that are no longer part of the new M3U so storage never bloats.
        pruneOrphansNotIn(urls)
        memoryCache.evictAll()
      }
      lastRegisteredSig = cleanSig

      // Determine which URLs are missing from disk.
      val missing = ArrayList<String>()
      for (u in urls) {
        if (released || gen != bulkSyncGen.get()) return@safeExec
        if (memoryCache.get(u) == null && !diskFileFor(u).exists()) {
          missing.add(u)
        }
      }

      if (missing.isEmpty()) {
        prefs.edit().putString(KEY_SYNCED_SIG, cleanSig).apply()
        pruneDiskCacheIfNeeded()
        return@safeExec
      }

      // If this playlist already finished a full sync pass and only a few broken URLs remain,
      // avoid aggressively re-fetching broken links on every single app launch.
      if (prevSyncedSig == cleanSig && missing.size <= maxOf(10, urls.size / 12)) {
        pruneDiskCacheIfNeeded()
        return@safeExec
      }

      // Schedule gentle low-priority background download of all missing logos (capped by disk budget).
      val remainingCount = AtomicInteger(missing.size)
      for (u in missing) {
        if (released || gen != bulkSyncGen.get()) return@safeExec
        enqueueFetch(u, useBulkPool = true, syncGen = gen) {
          if (!released && gen == bulkSyncGen.get() && remainingCount.decrementAndGet() == 0) {
            pruneDiskCacheIfNeeded()
            prefs.edit().putString(KEY_SYNCED_SIG, cleanSig).apply()
          }
        }
      }
    }
  }

  /** Legacy bridge kept for compatibility; delegates to syncPlaylistLogos(). */
  fun preloadFromJson(urlsJson: String) {
    syncPlaylistLogos("", urlsJson)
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
        enqueueFetch(url, useBulkPool = false, syncGen = bulkSyncGen.get()).get(4000, TimeUnit.MILLISECONDS)
      } catch (_: Throwable) {
        null
      }
    return logo?.let { toWebResourceResponse(it) }
  }

  fun clearAll() {
    bulkSyncGen.incrementAndGet()
    knownUrls.clear()
    lastRegisteredSig = ""
    prefs.edit().remove(KEY_SYNCED_SIG).apply()
    memoryCache.evictAll()
    inFlight.values.forEach { it.cancel(true) }
    inFlight.clear()
    runCatching { legacyDir.deleteRecursively() }
    runCatching { legacyDirV2.deleteRecursively() }
    runCatching { logoDir.deleteRecursively() }
    runCatching { logoDir.mkdirs() }
  }

  fun release() {
    released = true
    bulkSyncGen.incrementAndGet()
    inFlight.values.forEach { it.cancel(true) }
    inFlight.clear()
    runCatching { coordExecutor.shutdownNow() }
    runCatching { bulkExecutor.shutdownNow() }
    runCatching { onDemandExecutor.shutdownNow() }
    runCatching {
      client.dispatcher.executorService.shutdown()
      client.connectionPool.evictAll()
    }
  }

  private fun safeExec(pool: java.util.concurrent.ExecutorService, task: () -> Unit) {
    if (released || pool.isShutdown) return
    try {
      pool.execute(task)
    } catch (_: Throwable) {
      // Ignore submissions racing with release().
    }
  }

  private fun enqueueFetch(
    url: String,
    useBulkPool: Boolean,
    syncGen: Int,
    onDone: (() -> Unit)? = null,
  ): CompletableFuture<CachedLogo?> {
    inFlight[url]?.let { existing ->
      if (onDone != null) existing.whenComplete { _, _ -> onDone() }
      return existing
    }
    val promise = CompletableFuture<CachedLogo?>()
    val pool = if (useBulkPool) bulkExecutor else onDemandExecutor
    if (released || pool.isShutdown) {
      promise.complete(null)
      onDone?.invoke()
      return promise
    }
    val raced = inFlight.putIfAbsent(url, promise)
    if (raced != null) {
      if (onDone != null) raced.whenComplete { _, _ -> onDone() }
      return raced
    }

    try {
      pool.execute {
        var result: CachedLogo? = null
        try {
          if (!released && (!useBulkPool || syncGen == bulkSyncGen.get())) {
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
          onDone?.invoke()
        }
      }
    } catch (_: Throwable) {
      promise.complete(null)
      inFlight.remove(url, promise)
      onDone?.invoke()
    }
    return promise
  }

  private fun downloadAndCache(url: String): CachedLogo? {
    val req =
      Request.Builder()
        .url(url)
        .header(
          "User-Agent",
          "Mozilla/5.0 (Linux; Android 11; Mobile) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36",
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
        // Persist asynchronously so visible <img> rendering never waits on disk I/O.
        safeExec(coordExecutor) { writeToDisk(url, cached) }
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
      if (maxDim <= 0) return mime to bytes
      if (maxDim <= maxLogoDimPx && bytes.size <= 10_000 && mime == "image/webp") {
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
      // WebP supports alpha and shrinks logos ~5-8x vs PNG on ALL supported Android versions (API 24+).
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        scaled.compress(Bitmap.CompressFormat.WEBP_LOSSY, 70, out)
      } else {
        @Suppress("DEPRECATION")
        scaled.compress(Bitmap.CompressFormat.WEBP, 70, out)
      }
      scaled.recycle()
      val compressed = out.toByteArray()
      if (compressed.isNotEmpty() && (compressed.size < bytes.size || maxDim > maxLogoDimPx)) {
        "image/webp" to compressed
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
          else -> "image/webp"
        }
      CachedLogo(mime, all.copyOfRange(1, all.size))
    } catch (_: Throwable) {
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
          else -> 2
        }
      val payload = ByteArray(logo.bytes.size + 1)
      payload[0] = tag
      System.arraycopy(logo.bytes, 0, payload, 1, logo.bytes.size)
      val dest = diskFileFor(url)
      val tmp = File(logoDir, "${dest.name}.tmp")
      tmp.writeBytes(payload)
      if (!tmp.renameTo(dest)) {
        dest.writeBytes(payload)
        tmp.delete()
      }
    }
  }

  private fun pruneOrphansNotIn(urls: List<String>) {
    runCatching {
      val keepNames = HashSet<String>(urls.size)
      for (u in urls) keepNames.add("${sha256(u)}.lg")
      val files = logoDir.listFiles() ?: return@runCatching
      for (f in files) {
        if (f.isFile && (f.name.endsWith(".tmp") || f.name !in keepNames)) {
          f.delete()
        }
      }
    }
  }

  private fun pruneDiskCacheIfNeeded() {
    runCatching {
      val files = logoDir.listFiles()?.toList() ?: return@runCatching
      var total = files.sumOf { it.length() }
      if (total <= maxDiskBytes) return@runCatching
      val sorted = files.sortedBy { it.lastModified() }
      for (f in sorted) {
        if (total <= targetDiskBytes) break
        val len = f.length()
        if (f.delete()) total -= len
      }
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
        "Cache-Control" to "public, max-age=2592000, immutable",
      ),
      ByteArrayInputStream(logo.bytes),
    )

  private fun resolveImageMime(headerMime: String?, url: String, bytes: ByteArray): String? {
    if (headerMime != null && headerMime.startsWith("image/")) return headerMime
    if (headerMime != null && (headerMime.startsWith("text/html") || headerMime.contains("json"))) {
      return null
    }
    val cleanUrl = url.substringBefore('?').substringBefore('#').lowercase()
    return when {
      cleanUrl.endsWith(".webp") -> "image/webp"
      cleanUrl.endsWith(".png") -> "image/png"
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

  private fun computeListSig(urls: List<String>): String {
    val sb = StringBuilder(urls.size * 12)
    for (u in urls) sb.append(u).append('\n')
    return "${urls.size}:${sha256(sb.toString())}"
  }

  private fun isHttpUrl(url: String): Boolean =
    url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

  private fun sha256(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
    return digest.take(16).joinToString("") { "%02x".format(it) }
  }

  companion object {
    private const val PREFS_NAME = "rr_logo_cache_meta"
    private const val KEY_SYNCED_SIG = "synced_playlist_sig"
    private const val MAX_SINGLE_DOWNLOAD_BYTES = 2 * 1024 * 1024
  }
}
