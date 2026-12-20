package com.example.data

import android.util.Log
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class FirebaseRtdbRepository(
  private val prefs: AppPreferences,
) {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private val restClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .writeTimeout(10, TimeUnit.SECONDS)
      .build()
  }

  private val sseClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(0, TimeUnit.MILLISECONDS)
      .retryOnConnectionFailure(true)
      .build()
  }

  private val _rawConfigJson = MutableStateFlow("{}")
  val rawConfigJson: StateFlow<String> = _rawConfigJson.asStateFlow()

  private val _remoteConfig = MutableStateFlow(RemoteConfig())
  val remoteConfig: StateFlow<RemoteConfig> = _remoteConfig.asStateFlow()

  @Volatile private var currentRoot: JSONObject = JSONObject()
  @Volatile private var cacheLoaded = false

  private var streamJob: Job? = null
  private var activeSseCall: okhttp3.Call? = null

  fun startListening() {
    if (streamJob?.isActive == true) return
    streamJob =
      scope.launch {
        loadCachedConfigIfNeeded()
        // Immediate REST snapshot so cold start catches up right away, then stay on SSE.
        fetchConfigSnapshot()
        var backoffMs = 1200L
        while (isActive) {
          val ok = runSseLoop()
          if (!isActive) break
          backoffMs = if (ok) 1200L else (backoffMs * 2).coerceAtMost(15_000L)
          delay(backoffMs)
        }
      }
  }

  fun preloadCachedConfig() {
    loadCachedConfigIfNeeded()
  }

  @Synchronized
  private fun loadCachedConfigIfNeeded() {
    if (cacheLoaded) return
    cacheLoaded = true
    val cached = prefs.getCachedConfigJson() ?: return
    if (cached.isBlank() || cached == "{}") return
    try {
      val root = JSONObject(cached)
      currentRoot = root
      _rawConfigJson.value = cached
      _remoteConfig.value = RemoteConfigParser.parse(root)
    } catch (_: Exception) {}
  }

  fun stopListening() {
    streamJob?.cancel()
    streamJob = null
    try {
      activeSseCall?.cancel()
    } catch (_: Exception) {}
    activeSseCall = null
  }

  fun refreshConfigNow() {
    scope.launch { fetchConfigSnapshot() }
  }

  private suspend fun fetchConfigSnapshot() {
    withContext(Dispatchers.IO) {
      val req =
        Request.Builder()
          .url("$FIREBASE_RTDB_URL/$FIREBASE_APP_ROOT/config.json")
          .header("Cache-Control", "no-cache")
          .header("Pragma", "no-cache")
          .get()
          .build()
      try {
        restClient.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) return@withContext
          val body = resp.body?.string()?.trim() ?: return@withContext
          if (body == "null" || body.isBlank()) return@withContext
          val parsedRoot = JSONObject(body)
          publishRoot(parsedRoot)
        }
      } catch (e: Exception) {
        Log.d(TAG, "REST config fetch failed: ${e.message}")
      }
    }
  }

  private fun runSseLoop(): Boolean {
    val req =
      Request.Builder()
        .url("$FIREBASE_RTDB_URL/$FIREBASE_APP_ROOT/config.json")
        .header("Accept", "text/event-stream")
        .header("Cache-Control", "no-cache")
        .get()
        .build()

    val call = sseClient.newCall(req)
    activeSseCall = call

    return try {
      call.execute().use { resp ->
        if (!resp.isSuccessful) return false
        val source = resp.body?.source() ?: return false
        var eventName = ""
        val dataLines = StringBuilder()

        while (!source.exhausted()) {
          val line = source.readUtf8Line() ?: break
          when {
            line.startsWith("event:") -> {
              eventName = line.removePrefix("event:").trim()
            }
            line.startsWith("data:") -> {
              if (dataLines.isNotEmpty()) dataLines.append('\n')
              dataLines.append(line.removePrefix("data:").trim())
            }
            line.isEmpty() -> {
              val payload = dataLines.toString()
              dataLines.setLength(0)
              if (eventName == "put" || eventName == "patch") {
                handleRtdbEvent(eventName, payload)
              } else if (eventName == "cancel" || eventName == "auth_revoked") {
                return false
              }
              eventName = ""
            }
          }
        }
        true
      }
    } catch (_: IOException) {
      false
    } catch (e: Exception) {
      Log.d(TAG, "SSE error: ${e.message}")
      false
    } finally {
      activeSseCall = null
    }
  }

  @Synchronized
  private fun handleRtdbEvent(eventType: String, payload: String) {
    if (payload.isBlank() || payload == "null") return
    try {
      val updated = RemoteConfigParser.applyRtdbEvent(currentRoot, eventType, payload)
      publishRoot(updated)
    } catch (e: Exception) {
      Log.d(TAG, "SSE patch error: ${e.message}")
    }
  }

  @Synchronized
  private fun publishRoot(root: JSONObject) {
    val serialized = root.toString()
    currentRoot = root
    if (serialized != _rawConfigJson.value) {
      if (serialized.length <= MAX_CACHED_CONFIG_CHARS) {
        prefs.setCachedConfigJson(serialized)
      }
      _rawConfigJson.value = serialized
      _remoteConfig.value = RemoteConfigParser.parse(root)
    }
  }

  fun registerInstallAndVisit(mode: AppMode) {
    scope.launch {
      val deviceId = prefs.getOrCreateDeviceId()
      val serverTs = JSONObject().put(".sv", "timestamp")
      val bodyJson =
        JSONObject().apply {
          if (!prefs.isInstallRegistered()) {
            put("installedAt", serverTs)
          }
          put("lastSeen", serverTs)
          put("mode", mode.key)
        }
      val ok =
        patchJson(
          "$FIREBASE_RTDB_URL/$FIREBASE_APP_ROOT/installs/$deviceId.json",
          bodyJson.toString(),
        )
      if (ok && !prefs.isInstallRegistered()) {
        prefs.setInstallRegistered(true)
      }
    }
  }

  fun sendOnlineHeartbeat(mode: AppMode) {
    scope.launch {
      val deviceId = prefs.getOrCreateDeviceId()
      val serverTs = JSONObject().put(".sv", "timestamp")
      val bodyJson =
        JSONObject()
          .put("lastPing", serverTs)
          .put("mode", mode.key)
      putJson(
        "$FIREBASE_RTDB_URL/$FIREBASE_APP_ROOT/online_users/$deviceId.json",
        bodyJson.toString(),
      )
    }
  }

  fun clearOnlinePresence() {
    scope.launch {
      val deviceId = prefs.getOrCreateDeviceId()
      val req =
        Request.Builder()
          .url("$FIREBASE_RTDB_URL/$FIREBASE_APP_ROOT/online_users/$deviceId.json")
          .delete()
          .build()
      try {
        restClient.newCall(req).execute().close()
      } catch (_: Exception) {}
    }
  }

  private fun putJson(url: String, json: String): Boolean {
    val req = Request.Builder().url(url).put(json.toRequestBody(JSON_MEDIA_TYPE)).build()
    return try {
      restClient.newCall(req).execute().use { it.isSuccessful }
    } catch (_: Exception) {
      false
    }
  }

  private fun patchJson(url: String, json: String): Boolean {
    val req = Request.Builder().url(url).patch(json.toRequestBody(JSON_MEDIA_TYPE)).build()
    return try {
      restClient.newCall(req).execute().use { it.isSuccessful }
    } catch (_: Exception) {
      false
    }
  }

  companion object {
    private const val TAG = "FirebaseRtdbRepo"
    private const val MAX_CACHED_CONFIG_CHARS = 1_500_000
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
  }
}
