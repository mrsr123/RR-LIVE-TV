package com.example.data

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class PlaylistLoadResult(
  val channels: List<ChannelItem>,
  val sourceLabel: String,
  val fromCache: Boolean,
)

class PlaylistRepository(
  context: Context,
  private val prefs: AppPreferences,
) {

  private val appContext = context.applicationContext
  private val cachedPlaylistFile = File(appContext.filesDir, "rr_cached_playlist.m3u")
  private val customPlaylistFile = File(appContext.filesDir, "rr_custom_playlist.m3u")

  val httpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(8, TimeUnit.SECONDS)
      .readTimeout(12, TimeUnit.SECONDS)
      .writeTimeout(8, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .build()

  suspend fun loadCachedChannels(): List<ChannelItem> =
    withContext(Dispatchers.IO) {
      val customName = prefs.getCustomPlaylistFileName()
      if (!customName.isNullOrBlank() && customPlaylistFile.exists()) {
        val txt = runCatching { customPlaylistFile.readText() }.getOrNull()
        val parsed = txt?.let { M3uParser.parse(it) }.orEmpty()
        if (parsed.isNotEmpty()) return@withContext parsed
      }
      if (cachedPlaylistFile.exists()) {
        val txt = runCatching { cachedPlaylistFile.readText() }.getOrNull()
        val parsed = txt?.let { M3uParser.parse(it) }.orEmpty()
        if (parsed.isNotEmpty()) return@withContext parsed
      }
      emptyList()
    }

  suspend fun refreshPlaylist(remoteConfig: RemoteConfig): PlaylistLoadResult? =
    withContext(Dispatchers.IO) {
      // 1. User-picked local file takes highest precedence
      val customFile = prefs.getCustomPlaylistFileName()
      if (!customFile.isNullOrBlank() && customPlaylistFile.exists()) {
        val txt = runCatching { customPlaylistFile.readText() }.getOrNull()
        if (M3uParser.looksLikePlaylist(txt)) {
          val channels = M3uParser.parse(txt!!)
          if (channels.isNotEmpty()) {
            return@withContext PlaylistLoadResult(channels, "File: $customFile", fromCache = false)
          }
        }
      }

      // 2. User-entered custom URL
      val customUrl = prefs.getCustomPlaylistUrl()?.trim().orEmpty()
      if (customUrl.isNotBlank()) {
        val txt = fetchFirstValid(listOf(normalizeGithubUrl(customUrl)))
        if (txt != null) {
          val channels = M3uParser.parse(txt)
          if (channels.isNotEmpty()) {
            saveCachedText(txt)
            return@withContext PlaylistLoadResult(channels, "Custom Link", fromCache = false)
          }
        }
        val fallback = loadCachedChannels()
        if (fallback.isNotEmpty()) {
          return@withContext PlaylistLoadResult(fallback, "Cached", fromCache = true)
        }
        return@withContext null
      }

      // 3. Admin Panel direct playlist text (file / text mode)
      if (
        (remoteConfig.playlistMode.equals("file", ignoreCase = true) ||
          remoteConfig.playlistMode.equals("text", ignoreCase = true)) &&
          M3uParser.looksLikePlaylist(remoteConfig.directPlaylistText)
      ) {
        val channels = M3uParser.parse(remoteConfig.directPlaylistText)
        if (channels.isNotEmpty()) {
          saveCachedText(remoteConfig.directPlaylistText)
          return@withContext PlaylistLoadResult(channels, "Admin Direct", fromCache = false)
        }
      }

      // 4. Admin URL + GitHub/jsDelivr fast mirrors (shared identically by Mobile & TV)
      val candidates = LinkedHashSet<String>()
      val remoteUrl = normalizeGithubUrl(remoteConfig.m3uUrl)
      if (remoteUrl.startsWith("http", ignoreCase = true)) {
        candidates.add(remoteUrl)
      }
      DEFAULT_MIRRORS.forEach { candidates.add(it) }

      val txt = fetchFirstValid(candidates.toList())
      if (txt != null) {
        val channels = M3uParser.parse(txt)
        if (channels.isNotEmpty()) {
          saveCachedText(txt)
          return@withContext PlaylistLoadResult(channels, "Live Sync", fromCache = false)
        }
      }

      val cached = loadCachedChannels()
      if (cached.isNotEmpty()) {
        return@withContext PlaylistLoadResult(cached, "Offline Cache", fromCache = true)
      }
      null
    }

  suspend fun saveCustomUrlAndLoad(rawUrl: String): PlaylistLoadResult? =
    withContext(Dispatchers.IO) {
      val trimmed = normalizeGithubUrl(rawUrl)
      if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
        return@withContext null
      }
      val txt = fetchUrlText(trimmed) ?: return@withContext null
      if (!M3uParser.looksLikePlaylist(txt)) return@withContext null
      val channels = M3uParser.parse(txt)
      if (channels.isEmpty()) return@withContext null

      prefs.setCustomPlaylistUrl(trimmed)
      prefs.setCustomPlaylistFileName(null)
      runCatching { customPlaylistFile.delete() }
      saveCachedText(txt)
      PlaylistLoadResult(channels, "Custom Link", fromCache = false)
    }

  suspend fun saveCustomFileUriAndLoad(uri: Uri, displayName: String): PlaylistLoadResult? =
    withContext(Dispatchers.IO) {
      val txt =
        runCatching {
          appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull() ?: return@withContext null

      if (!M3uParser.looksLikePlaylist(txt)) return@withContext null
      val channels = M3uParser.parse(txt)
      if (channels.isEmpty()) return@withContext null

      runCatching { customPlaylistFile.writeText(txt) }
      prefs.setCustomPlaylistFileName(displayName.ifBlank { "custom.m3u" })
      prefs.setCustomPlaylistUrl(null)
      saveCachedText(txt)
      PlaylistLoadResult(channels, "File: $displayName", fromCache = false)
    }

  suspend fun resetToDefaultPlaylist(remoteConfig: RemoteConfig): PlaylistLoadResult? =
    withContext(Dispatchers.IO) {
      prefs.setCustomPlaylistUrl(null)
      prefs.setCustomPlaylistFileName(null)
      runCatching { customPlaylistFile.delete() }
      runCatching { cachedPlaylistFile.delete() }
      refreshPlaylist(remoteConfig)
    }

  private fun saveCachedText(txt: String) {
    runCatching { cachedPlaylistFile.writeText(txt) }
  }

  private suspend fun fetchFirstValid(urls: List<String>): String? = coroutineScope {
    if (urls.isEmpty()) return@coroutineScope null
    // Try primary URL first quickly; if it fails or returns null, race remaining mirrors
    val primary = fetchUrlText(urls.first())
    if (M3uParser.looksLikePlaylist(primary)) return@coroutineScope primary

    val rest = urls.drop(1)
    if (rest.isEmpty()) return@coroutineScope null

    val deferreds = rest.map { url -> async { fetchUrlText(url) } }
    val pending = deferreds.toMutableList()
    var found: String? = null
    while (pending.isNotEmpty() && found == null) {
      val result =
        select<Pair<kotlinx.coroutines.Deferred<String?>, String?>> {
          pending.forEach { d -> d.onAwait { res -> d to res } }
        }
      pending.remove(result.first)
      if (M3uParser.looksLikePlaylist(result.second)) {
        found = result.second
      }
    }
    pending.forEach { it.cancel() }
    found
  }

  private fun fetchUrlText(url: String): String? {
    val busted =
      if (url.contains('?')) "$url&_=${System.currentTimeMillis()}"
      else "$url?_=${System.currentTimeMillis()}"
    val req =
      Request.Builder()
        .url(busted)
        .header("User-Agent", "RR-LIVE-TV/1.0.5 (Android)")
        .header("Cache-Control", "no-cache")
        .get()
        .build()
    return try {
      httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return null
        val body = resp.body?.string()
        if (M3uParser.looksLikePlaylist(body)) body else null
      }
    } catch (e: Exception) {
      Log.d(TAG, "Playlist fetch failed for $url: ${e.message}")
      null
    }
  }

  private fun normalizeGithubUrl(raw: String): String {
    val trimmed = raw.trim()
    val ghMatch = GITHUB_WEB_REGEX.find(trimmed) ?: return trimmed
    val user = ghMatch.groupValues[1]
    val repo = ghMatch.groupValues[2]
    val tail = ghMatch.groupValues[3]
    return "https://raw.githubusercontent.com/$user/$repo/$tail"
  }

  companion object {
    private const val TAG = "PlaylistRepo"
    private val GITHUB_WEB_REGEX =
      Regex("""^https?://github\.com/([^/]+)/([^/]+)/(?:blob|raw)/(.+)$""", RegexOption.IGNORE_CASE)
    private val DEFAULT_MIRRORS =
      listOf(
        "https://raw.githubusercontent.com/mrsr123/RR-playlist-m3u/refs/heads/main/rr.m3u",
        "https://raw.githubusercontent.com/mrsr123/RR-playlist-m3u/main/rr.m3u",
        "https://github.com/mrsr123/RR-playlist-m3u/raw/refs/heads/main/rr.m3u",
        "https://cdn.jsdelivr.net/gh/mrsr123/RR-playlist-m3u@main/rr.m3u",
      )
  }
}
