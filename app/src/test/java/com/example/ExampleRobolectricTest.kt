package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppMode
import com.example.data.AppPreferences
import com.example.data.DEFAULT_M3U_URL
import com.example.data.RemoteConfigParser
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `app name matches RR LIVE TV`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("RR LIVE TV", appName)
  }

  @Test
  fun `app preferences persists mode only after selection`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val prefs = AppPreferences(context)
    assertNull(prefs.getAppMode())

    prefs.setAppMode(AppMode.TV)
    assertEquals(AppMode.TV, prefs.getAppMode())

    prefs.setAppMode(AppMode.MOBILE)
    assertEquals(AppMode.MOBILE, prefs.getAppMode())
  }

  @Test
  fun `remote config parser applies put and patch SSE events`() {
    val initialPayload =
      """
      {
        "path": "/",
        "data": {
          "playlistMode": "url",
          "m3uUrl": "https://example.com/live.m3u",
          "maintenance": { "enabled": false, "message": "" },
          "notice": { "id": 10, "enabled": true, "title": "Update", "text": "New channels", "duration": 8 },
          "ads": { "id": 20, "enabled": true, "imageUrl": "https://example.com/ad.png", "note": "Promo", "duration": 5 }
        }
      }
      """.trimIndent()

    val rootAfterPut = RemoteConfigParser.applyRtdbEvent(JSONObject(), "put", initialPayload)
    val cfg1 = RemoteConfigParser.parse(rootAfterPut)
    assertEquals("https://example.com/live.m3u", cfg1.m3uUrl)
    assertFalse(cfg1.maintenance.enabled)
    assertTrue(cfg1.notice.enabled)
    assertEquals(10L, cfg1.notice.id)
    assertEquals(8, cfg1.notice.durationSec)
    assertTrue(cfg1.ads.enabled)
    assertEquals(20L, cfg1.ads.id)

    val patchPayload =
      """
      {
        "path": "/maintenance",
        "data": { "enabled": true, "message": "Server upgrade" }
      }
      """.trimIndent()
    val rootAfterPatch = RemoteConfigParser.applyRtdbEvent(rootAfterPut, "patch", patchPayload)
    val cfg2 = RemoteConfigParser.parse(rootAfterPatch)
    assertTrue(cfg2.maintenance.enabled)
    assertEquals("Server upgrade", cfg2.maintenance.message)
    assertEquals(10L, cfg2.notice.id)

    val emptyCfg = RemoteConfigParser.parse("{}")
    assertEquals(DEFAULT_M3U_URL, emptyCfg.m3uUrl)
  }

  @Test
  fun `remote config supports ads with note or linkUrl only and flexible ids`() {
    val json =
      """
      {
        "ads": {
          "id": "987654",
          "enabled": true,
          "imageUrl": "",
          "note": "Big Match Live Tonight",
          "linkUrl": "https://t.me/rrlivetv",
          "duration": "10"
        }
      }
      """.trimIndent()
    val cfg = RemoteConfigParser.parse(json)
    assertTrue(cfg.ads.enabled)
    assertEquals(987654L, cfg.ads.id)
    assertEquals(987654L, cfg.ads.effectiveId)
    assertTrue(cfg.ads.hasContent)
    assertEquals(10, cfg.ads.durationSec)
  }

  @Test
  fun `remote config accepts durationSec fallback for notice and ads`() {
    val json =
      """
      {
        "notice": { "id": 1, "enabled": true, "title": "Info", "text": "Hello", "durationSec": 7 },
        "ads": { "id": 2, "enabled": true, "note": "Offer", "durationSec": 12 }
      }
      """.trimIndent()
    val cfg = RemoteConfigParser.parse(json)
    assertEquals(7, cfg.notice.durationSec)
    assertEquals(12, cfg.ads.durationSec)
  }

  @Test
  fun `asset vault decrypts protected mobile and tv assets and injects insets`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val mobileHtml = com.example.data.AssetVault.loadHtml(context, AppMode.MOBILE)
    val tvHtml = com.example.data.AssetVault.loadHtml(context, AppMode.TV)
    assertTrue(mobileHtml.contains("</head>", ignoreCase = true))
    assertTrue(mobileHtml.contains("reloadApp"))
    assertTrue(tvHtml.contains("</head>", ignoreCase = true))
    assertTrue(tvHtml.contains("reloadApp"))
    assertTrue(mobileHtml.contains("getCachedPlaylist"))
    assertTrue(mobileHtml.contains("notifyReady"))
    assertTrue(tvHtml.contains("getCachedPlaylist"))
    assertTrue(tvHtml.contains("notifyReady"))

    val injected = com.example.data.AssetVault.injectSafeAreaInsets(mobileHtml, 28, 16, 0, 0)
    val styleIdx = injected.indexOf("id=\"rr-init-insets\"")
    val headCloseIdx = injected.indexOf("</head>", ignoreCase = true)
    assertTrue(styleIdx in 0 until headCloseIdx)
    assertTrue(injected.contains("--rr-sat:28px"))
    assertTrue(injected.contains("--rr-sab:16px"))
  }

  @Test
  fun `playlist disk cache validates saves preloads and clears`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    com.example.data.PlaylistDiskCache.clearAll(context)
    assertEquals("", com.example.data.PlaylistDiskCache.preloadIntoMemory(context, AppMode.TV))
    assertFalse(com.example.data.PlaylistDiskCache.isValidPlaylist("<html><body>404</body></html>"))
    assertTrue(
      com.example.data.PlaylistDiskCache.isValidPlaylist(
        "#EXTM3U\n#EXTINF:-1,Test Channel\nhttps://example.com/live.m3u8",
      ),
    )

    val sample = "#EXTM3U\n#EXTINF:-1,RR Demo\nhttps://example.com/demo.m3u8"
    com.example.data.PlaylistDiskCache.save(context, AppMode.TV, sample)
    assertEquals(sample, com.example.data.PlaylistDiskCache.getMemory(AppMode.TV))
    com.example.data.PlaylistDiskCache.clearAll(context)
    assertEquals("", com.example.data.PlaylistDiskCache.getMemory(AppMode.TV))
  }
}

