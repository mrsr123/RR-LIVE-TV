package com.example.data

import org.json.JSONArray
import org.json.JSONObject

const val FIREBASE_RTDB_URL = "https://rr-live-tv-56f76-default-rtdb.firebaseio.com"
const val FIREBASE_APP_ROOT = "rr_live_tv_v2"
const val DEFAULT_M3U_URL = "https://raw.githubusercontent.com/mrsr123/RR-playlist-m3u/main/rr.m3u"

enum class AppMode(val key: String) {
  MOBILE("mobile"),
  TV("tv");

  companion object {
    fun fromKey(key: String?): AppMode? =
      entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
  }
}

data class MaintenanceConfig(
  val enabled: Boolean = false,
  val message: String = "",
)

data class NoticeConfig(
  val id: Long = 0L,
  val enabled: Boolean = false,
  val title: String = "",
  val text: String = "",
  val linkUrl: String = "",
  val buttonText: String = "",
  val durationSec: Int = 0,
) {
  val hasContent: Boolean
    get() = title.isNotBlank() || text.isNotBlank() || linkUrl.isNotBlank()

  val effectiveId: Long
    get() =
      if (id != 0L) id
      else stableNonZeroHash("$title|$text|$linkUrl")
}

data class AdsConfig(
  val id: Long = 0L,
  val enabled: Boolean = false,
  val imageUrl: String = "",
  val note: String = "",
  val linkUrl: String = "",
  val durationSec: Int = 0,
) {
  val hasContent: Boolean
    get() = imageUrl.isNotBlank() || note.isNotBlank() || linkUrl.isNotBlank()

  val effectiveId: Long
    get() =
      if (id != 0L) id
      else stableNonZeroHash("$imageUrl|$note|$linkUrl")
}

private fun stableNonZeroHash(raw: String): Long {
  val h = kotlin.math.abs(raw.hashCode().toLong())
  return if (h == 0L) 1L else h
}

data class RemoteConfig(
  val playlistMode: String = "url",
  val m3uUrl: String = DEFAULT_M3U_URL,
  val directPlaylistText: String = "",
  val m3uFileName: String = "",
  val playlistVersion: String = "",
  val playlistUpdatedAt: Long = 0L,
  val maintenance: MaintenanceConfig = MaintenanceConfig(),
  val notice: NoticeConfig = NoticeConfig(),
  val ads: AdsConfig = AdsConfig(),
)

object RemoteConfigParser {

  private fun optFlexibleLong(obj: JSONObject?, key: String): Long {
    if (obj == null || !obj.has(key) || obj.isNull(key)) return 0L
    val raw = obj.opt(key)
    return when (raw) {
      is Number -> raw.toLong()
      is String -> raw.trim().toLongOrNull() ?: raw.trim().toDoubleOrNull()?.toLong() ?: 0L
      else -> 0L
    }
  }

  private fun optFlexibleInt(obj: JSONObject?, key: String): Int {
    if (obj == null || !obj.has(key) || obj.isNull(key)) return 0
    val raw = obj.opt(key)
    return when (raw) {
      is Number -> raw.toInt()
      is String -> raw.trim().toIntOrNull() ?: raw.trim().toDoubleOrNull()?.toInt() ?: 0
      else -> 0
    }
  }

  fun parse(rawJson: String?): RemoteConfig {
    if (rawJson.isNullOrBlank()) return RemoteConfig()
    return try {
      val root = JSONObject(rawJson)
      parse(root)
    } catch (_: Exception) {
      RemoteConfig()
    }
  }

  fun parse(root: JSONObject): RemoteConfig {
    val maintObj = root.optJSONObject("maintenance")
    val noticeObj = root.optJSONObject("notice")
    val adsObj = root.optJSONObject("ads")

    val rawUrl = root.optString("m3uUrl", "").trim()
    val playlistMode = root.optString("playlistMode", "url").ifBlank { "url" }

    return RemoteConfig(
      playlistMode = playlistMode,
      m3uUrl = rawUrl.ifBlank { DEFAULT_M3U_URL },
      directPlaylistText = root.optString("directPlaylistText", ""),
      m3uFileName = root.optString("m3uFileName", ""),
      playlistVersion = root.optString("playlistVersion", ""),
      playlistUpdatedAt = optFlexibleLong(root, "playlistUpdatedAt"),
      maintenance =
        MaintenanceConfig(
          enabled = maintObj?.optBoolean("enabled", false) ?: false,
          message = maintObj?.optString("message", "") ?: "",
        ),
      notice =
        NoticeConfig(
          id = optFlexibleLong(noticeObj, "id"),
          enabled = noticeObj?.optBoolean("enabled", false) ?: false,
          title = noticeObj?.optString("title", "") ?: "",
          text = noticeObj?.optString("text", "") ?: "",
          linkUrl = noticeObj?.optString("linkUrl", "") ?: "",
          buttonText = noticeObj?.optString("buttonText", "") ?: "",
          durationSec =
            if (noticeObj != null && noticeObj.has("duration")) {
              optFlexibleInt(noticeObj, "duration").coerceAtLeast(0)
            } else {
              optFlexibleInt(noticeObj, "durationSec").coerceAtLeast(0)
            },
        ),
      ads =
        AdsConfig(
          id = optFlexibleLong(adsObj, "id"),
          enabled = adsObj?.optBoolean("enabled", false) ?: false,
          imageUrl = adsObj?.optString("imageUrl", "") ?: "",
          note = adsObj?.optString("note", "") ?: "",
          linkUrl = adsObj?.optString("linkUrl", "") ?: "",
          durationSec =
            if (adsObj != null && adsObj.has("duration")) {
              optFlexibleInt(adsObj, "duration").coerceAtLeast(0)
            } else {
              optFlexibleInt(adsObj, "durationSec").coerceAtLeast(0)
            },
        ),
    )
  }

  /**
   * Applies a Firebase RTDB SSE `put` or `patch` event to an existing config [JSONObject].
   * Always returns a fresh copy representing the updated config root.
   */
  fun applyRtdbEvent(currentRoot: JSONObject, eventType: String, payloadJson: String): JSONObject {
    val event = JSONObject(payloadJson)
    val path = event.optString("path", "/")
    val data = event.opt("data")
    val copy = cloneJsonObject(currentRoot)
    val segments = path.split('/').filter { it.isNotEmpty() }

    if (eventType == "put") {
      if (segments.isEmpty()) {
        return when (data) {
          is JSONObject -> cloneJsonObject(data)
          else -> JSONObject()
        }
      }
      setAtPath(copy, segments, data)
      return copy
    }

    if (eventType == "patch" && data is JSONObject) {
      if (segments.isEmpty()) {
        mergeInto(copy, data)
        return copy
      }
      val target = ensureObjectAtPath(copy, segments)
      mergeInto(target, data)
      return copy
    }

    return copy
  }

  private fun setAtPath(root: JSONObject, segments: List<String>, value: Any?) {
    var cursor = root
    for (i in 0 until segments.lastIndex) {
      val key = segments[i]
      val existing = cursor.optJSONObject(key)
      if (existing != null) {
        cursor = existing
      } else {
        if (value == null || value === JSONObject.NULL) return
        val next = JSONObject()
        cursor.put(key, next)
        cursor = next
      }
    }
    val leafKey = segments.last()
    if (value == null || value === JSONObject.NULL) {
      cursor.remove(leafKey)
    } else {
      cursor.put(leafKey, cloneAny(value))
    }
  }

  private fun ensureObjectAtPath(root: JSONObject, segments: List<String>): JSONObject {
    var cursor = root
    for (key in segments) {
      val existing = cursor.optJSONObject(key)
      if (existing != null) {
        cursor = existing
      } else {
        val next = JSONObject()
        cursor.put(key, next)
        cursor = next
      }
    }
    return cursor
  }

  private fun mergeInto(target: JSONObject, patch: JSONObject) {
    val keys = patch.keys()
    while (keys.hasNext()) {
      val key = keys.next()
      val value = patch.opt(key)
      if (value == null || value === JSONObject.NULL) {
        target.remove(key)
      } else if (value is JSONObject) {
        val existing = target.optJSONObject(key)
        if (existing != null) {
          mergeInto(existing, value)
        } else {
          target.put(key, cloneJsonObject(value))
        }
      } else {
        target.put(key, cloneAny(value))
      }
    }
  }

  private fun cloneJsonObject(obj: JSONObject): JSONObject = JSONObject(obj.toString())

  private fun cloneAny(value: Any?): Any? =
    when (value) {
      is JSONObject -> JSONObject(value.toString())
      is JSONArray -> JSONArray(value.toString())
      else -> value
    }
}
