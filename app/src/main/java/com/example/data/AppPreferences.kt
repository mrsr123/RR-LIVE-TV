package com.example.data

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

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

  companion object {
    private const val PREFS_NAME = "rr_live_tv_prefs"
    private const val KEY_DEVICE_ID = "rr_device_id"
    private const val KEY_APP_MODE = "rr_app_mode"
    private const val KEY_CACHED_CONFIG_JSON = "rr_remote_config_json"
    private const val KEY_LAST_NOTICE_ID = "rr_last_notice_id"
    private const val KEY_LAST_AD_ID = "rr_last_ad_id"
    private const val KEY_INSTALL_REGISTERED = "rr_install_registered"
  }
}
