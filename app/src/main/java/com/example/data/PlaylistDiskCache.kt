package com.example.data

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import okhttp3.OkHttpClient
import okhttp3.Request

object PlaylistDiskCache {
  private const val TV_FILE = "pl_cache_tv.m3u"
  private const val MOBILE_FILE = "pl_cache_mobile.m3u"
  private const val MAX_PLAYLIST_CHARS = 8_000_000

  private const val DEFAULT_REFS_URL =
    "https://raw.githubusercontent.com/mrsr123/RR-playlist-m3u/refs/heads/main/rr.m3u"
  private const val DEFAULT_MAIN_URL =
    "https://raw.githubusercontent.com/mrsr123/RR-playlist-m3u/main/rr.m3u"
  private const val DEFAULT_MIRROR_URL =
    "https://cdn.jsdelivr.net/gh/mrsr123/RR-playlist-m3u@main/rr.m3u"

  private val memCache = ConcurrentHashMap<AppMode, String>()
  private val fileLock = Any()

  private val prefetchClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(5, TimeUnit.SECONDS)
      .readTimeout(8, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .build()
  }

  private fun cacheFile(context: Context, mode: AppMode): File =
    File(context.applicationContext.filesDir, if (mode == AppMode.TV) TV_FILE else MOBILE_FILE)

  fun isValidPlaylist(raw: String?): Boolean {
    if (raw.isNullOrBlank()) return false
    val trimmed = raw.removePrefix("\uFEFF").trimStart()
    if (trimmed.isEmpty()) return false
    if (trimmed.startsWith("<!doctype", ignoreCase = true) ||
      trimmed.startsWith("<html", ignoreCase = true)
    ) {
      return false
    }
    return trimmed.contains("#EXTINF", ignoreCase = true) ||
      trimmed.contains("#EXTM3U", ignoreCase = true) ||
      Regex("""^https?://""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
        .containsMatchIn(trimmed)
  }

  fun preloadIntoMemory(context: Context, mode: AppMode): String {
    memCache[mode]?.let { if (it.isNotEmpty()) return it }
    val loaded =
      synchronized(fileLock) {
        val f = cacheFile(context, mode)
        if (!f.exists() || !f.isFile) {
          ""
        } else {
          runCatching { f.readText(Charsets.UTF_8) }
            .getOrDefault("")
            .takeIf { isValidPlaylist(it) }
            .orEmpty()
        }
      }
    if (loaded.isNotEmpty()) {
      memCache[mode] = loaded
    }
    return loaded
  }

  fun getMemory(mode: AppMode): String = memCache[mode].orEmpty()

  fun save(context: Context, mode: AppMode, text: String) {
    if (text.isBlank()) {
      memCache.remove(mode)
      thread(isDaemon = true, name = "rr-pl-del") {
        synchronized(fileLock) {
          runCatching { cacheFile(context, mode).delete() }
        }
      }
      return
    }
    if (text.length > MAX_PLAYLIST_CHARS || !isValidPlaylist(text)) return
    memCache[mode] = text
    val appCtx = context.applicationContext
    thread(isDaemon = true, name = "rr-pl-save") {
      synchronized(fileLock) {
        runCatching {
          val dest = cacheFile(appCtx, mode)
          val tmp = File(appCtx.filesDir, "${dest.name}.tmp")
          tmp.writeText(text, Charsets.UTF_8)
          if (!tmp.renameTo(dest)) {
            dest.writeText(text, Charsets.UTF_8)
            tmp.delete()
          }
        }
      }
    }
  }

  fun clearAll(context: Context) {
    memCache.clear()
    val appCtx = context.applicationContext
    synchronized(fileLock) {
      runCatching { File(appCtx.filesDir, TV_FILE).delete() }
      runCatching { File(appCtx.filesDir, MOBILE_FILE).delete() }
      runCatching { File(appCtx.filesDir, "$TV_FILE.tmp").delete() }
      runCatching { File(appCtx.filesDir, "$MOBILE_FILE.tmp").delete() }
    }
  }

  fun prefetchIfEmpty(
    context: Context,
    mode: AppMode,
    remoteConfig: RemoteConfig,
  ): String? {
    val existing = preloadIntoMemory(context, mode)
    if (existing.isNotEmpty()) return existing

    if ((remoteConfig.playlistMode == "file" || remoteConfig.playlistMode == "text") &&
      isValidPlaylist(remoteConfig.directPlaylistText)
    ) {
      save(context, mode, remoteConfig.directPlaylistText)
      return remoteConfig.directPlaylistText
    }

    val defaultUrls = listOf(DEFAULT_REFS_URL, DEFAULT_MAIN_URL, DEFAULT_MIRROR_URL)
    val configured = remoteConfig.m3uUrl.trim()
    val hasCustomRemote =
      (configured.startsWith("http://", ignoreCase = true) ||
        configured.startsWith("https://", ignoreCase = true)) &&
        normalizeGitHubRaw(configured) !in defaultUrls

    val result =
      if (hasCustomRemote) {
        fetchRace(listOf(normalizeGitHubRaw(configured)), 10L)
          ?: fetchRace(defaultUrls, 8L)
      } else {
        fetchRace(defaultUrls, 10L)
      }

    if (result != null && isValidPlaylist(result)) {
      save(context, mode, result)
      return result
    }
    return null
  }

  private fun fetchRace(candidates: List<String>, timeoutSeconds: Long): String? {
    val unique = candidates.distinct()
    if (unique.isEmpty()) return null
    val winner = java.util.concurrent.CompletableFuture<String?>()
    val remaining = java.util.concurrent.atomic.AtomicInteger(unique.size)
    val calls = java.util.concurrent.CopyOnWriteArrayList<okhttp3.Call>()
    for (url in unique) {
      thread(isDaemon = true, name = "rr-pl-race") {
        val req =
          Request.Builder()
            .url(url)
            .header("User-Agent", "RR-LIVE-TV/1.0.5")
            .header("Cache-Control", "no-cache")
            .get()
            .build()
        val call = prefetchClient.newCall(req)
        calls.add(call)
        try {
          if (!winner.isDone) {
            call.execute().use { resp ->
              if (resp.isSuccessful) {
                val body = resp.body?.string()
                if (body != null && isValidPlaylist(body) && winner.complete(body)) {
                  calls.forEach { if (it !== call) runCatching { it.cancel() } }
                }
              }
            }
          }
        } catch (_: Exception) {
        } finally {
          if (remaining.decrementAndGet() == 0 && !winner.isDone) {
            winner.complete(null)
          }
        }
      }
    }
    return runCatching { winner.get(timeoutSeconds, TimeUnit.SECONDS) }.getOrNull()
  }

  private fun normalizeGitHubRaw(url: String): String =
    Regex("""^https?://github\.com/([^/]+)/([^/]+)/(?:blob|raw)/(.+)$""", RegexOption.IGNORE_CASE)
      .matchEntire(url)
      ?.let { m ->
        "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}/${m.groupValues[3]}"
      } ?: url
}
