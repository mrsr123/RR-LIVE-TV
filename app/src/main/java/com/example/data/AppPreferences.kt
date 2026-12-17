package com.example.data

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID
import org.json.JSONArray

class AppPreferences(context: Context) {

  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun getOrCreateDeviceId(): String {
    val existing = prefs.getString(KEY_DEVICE_ID, null)
    if (!existing.isNullOrBlank()) return existing
    val created = "rr_" + UUID.randomUUID().toString().replace("-", "").take(16)
    prefs.edit().putString(KEY_DEVICE_ID, created).apply()
    return created
  }

  fun getAppMode(): AppMode? = AppMode.fromKey(prefs.getString(KEY_APP_MODE, null))

  fun setAppMode(mode: AppMode) {
    prefs.edit().putString(KEY_APP_MODE, mode.key).apply()
  }

  fun getCachedConfigJson(): String? = prefs.getString(KEY_CACHED_CONFIG_JSON, null)

  fun setCachedConfigJson(rawJson: String) {
    prefs.edit().putString(KEY_CACHED_CONFIG_JSON, rawJson).apply()
  }

  fun getLastSeenNoticeId(): Long = prefs.getLong(KEY_LAST_NOTICE_ID, 0L)

  fun setLastSeenNoticeId(id: Long) {
    prefs.edit().putLong(KEY_LAST_NOTICE_ID, id).apply()
  }

  fun getLastSeenAdId(): Long = prefs.getLong(KEY_LAST_AD_ID, 0L)

  fun setLastSeenAdId(id: Long) {
    prefs.edit().putLong(KEY_LAST_AD_ID, id).apply()
  }

  fun isInstallRegistered(): Boolean = prefs.getBoolean(KEY_INSTALL_REGISTERED, false)

  fun setInstallRegistered(registered: Boolean) {
    prefs.edit().putBoolean(KEY_INSTALL_REGISTERED, registered).apply()
  }

  fun getFavoriteKeys(): List<String> = getStringList(KEY_FAV_KEYS)

  fun setFavoriteKeys(keys: List<String>) = setStringList(KEY_FAV_KEYS, keys)

  fun getRecentKeys(): List<String> = getStringList(KEY_RECENT_KEYS)

  fun setRecentKeys(keys: List<String>) = setStringList(KEY_RECENT_KEYS, keys)

  fun getLastChannelUrl(): String? = prefs.getString(KEY_LAST_CHANNEL_URL, null)

  fun setLastChannelUrl(url: String?) {
    prefs.edit().putString(KEY_LAST_CHANNEL_URL, url).apply()
  }

  fun getLastChannelKey(): String? = prefs.getString(KEY_LAST_CHANNEL_KEY, null)

  fun setLastChannelKey(key: String?) {
    prefs.edit().putString(KEY_LAST_CHANNEL_KEY, key).apply()
  }

  fun getLanguage(): AppLanguage = AppLanguage.fromCode(prefs.getString(KEY_LANGUAGE, null))

  fun setLanguage(lang: AppLanguage) {
    prefs.edit().putString(KEY_LANGUAGE, lang.code).apply()
  }

  fun getThemeId(): String = prefs.getString(KEY_THEME_ID, "ruby") ?: "ruby"

  fun setThemeId(id: String) {
    prefs.edit().putString(KEY_THEME_ID, id).apply()
  }

  fun isAutoPlayEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_PLAY, true)

  fun setAutoPlayEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUTO_PLAY, enabled).apply()
  }

  fun isGridView(): Boolean = prefs.getBoolean(KEY_GRID_VIEW, true)

  fun setGridView(isGrid: Boolean) {
    prefs.edit().putBoolean(KEY_GRID_VIEW, isGrid).apply()
  }

  fun getAspectRatioIndex(): Int = prefs.getInt(KEY_RATIO_INDEX, 0)

  fun setAspectRatioIndex(index: Int) {
    prefs.edit().putInt(KEY_RATIO_INDEX, index).apply()
  }

  fun getCustomPlaylistUrl(): String? = prefs.getString(KEY_CUSTOM_PLAYLIST_URL, null)

  fun setCustomPlaylistUrl(url: String?) {
    prefs.edit().putString(KEY_CUSTOM_PLAYLIST_URL, url).apply()
  }

  fun getCustomPlaylistFileName(): String? = prefs.getString(KEY_CUSTOM_PLAYLIST_FILE, null)

  fun setCustomPlaylistFileName(name: String?) {
    prefs.edit().putString(KEY_CUSTOM_PLAYLIST_FILE, name).apply()
  }

  fun clearUserMediaData() {
    prefs.edit()
      .remove(KEY_FAV_KEYS)
      .remove(KEY_RECENT_KEYS)
      .remove(KEY_LAST_CHANNEL_URL)
      .remove(KEY_LAST_CHANNEL_KEY)
      .remove(KEY_CUSTOM_PLAYLIST_URL)
      .remove(KEY_CUSTOM_PLAYLIST_FILE)
      .remove(KEY_RATIO_INDEX)
      .apply()
  }

  private fun getStringList(key: String): List<String> {
    val raw = prefs.getString(key, null) ?: return emptyList()
    return try {
      val arr = JSONArray(raw)
      List(arr.length()) { idx -> arr.optString(idx) }.filter { it.isNotBlank() }
    } catch (_: Exception) {
      emptyList()
    }
  }

  private fun setStringList(key: String, values: List<String>) {
    val arr = JSONArray()
    values.forEach { arr.put(it) }
    prefs.edit().putString(key, arr.toString()).apply()
  }

  companion object {
    private const val PREFS_NAME = "rr_live_tv_prefs"
    private const val KEY_DEVICE_ID = "rr_device_id"
    private const val KEY_APP_MODE = "rr_app_mode"
    private const val KEY_CACHED_CONFIG_JSON = "rr_remote_config_json"
    private const val KEY_LAST_NOTICE_ID = "rr_last_notice_id"
    private const val KEY_LAST_AD_ID = "rr_last_ad_id"
    private const val KEY_INSTALL_REGISTERED = "rr_install_registered"
    private const val KEY_FAV_KEYS = "rr_fav_keys"
    private const val KEY_RECENT_KEYS = "rr_recent_keys"
    private const val KEY_LAST_CHANNEL_URL = "rr_last_ch_url"
    private const val KEY_LAST_CHANNEL_KEY = "rr_last_ch_key"
    private const val KEY_LANGUAGE = "rr_lang"
    private const val KEY_THEME_ID = "rr_theme_id"
    private const val KEY_AUTO_PLAY = "rr_auto_play"
    private const val KEY_GRID_VIEW = "rr_grid_view"
    private const val KEY_RATIO_INDEX = "rr_ratio_idx"
    private const val KEY_CUSTOM_PLAYLIST_URL = "rr_custom_playlist_url"
    private const val KEY_CUSTOM_PLAYLIST_FILE = "rr_custom_playlist_file"
  }
}
