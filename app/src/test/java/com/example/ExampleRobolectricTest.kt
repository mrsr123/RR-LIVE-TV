package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppLanguage
import com.example.data.AppMode
import com.example.data.AppPreferences
import com.example.data.DEFAULT_M3U_URL
import com.example.data.M3uParser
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

    prefs.setLanguage(AppLanguage.EN)
    assertEquals(AppLanguage.EN, prefs.getLanguage())

    prefs.setFavoriteKeys(listOf("somoy", "gtv"))
    assertEquals(listOf("somoy", "gtv"), prefs.getFavoriteKeys())
  }

  @Test
  fun `m3u parser parses EXTINF groups logos and pipe headers cleanly`() {
    val sample =
      "\uFEFF#EXTM3U\n" +
        "#EXTINF:-1 tvg-logo=\"https://img.example/1.png\" group-title=\"News\",01. Somoy TV HD\n" +
        "https://stream.example.com/somoy/index.m3u8|User-Agent=CustomUA&Referer=https://ref.example\n" +
        "#EXTGRP:Sports\n" +
        "#EXTINF:-1,T Sports Live\n" +
        "https://stream.example.com/tsports.m3u8\n"

    val parsed = M3uParser.parse(sample)
    assertEquals(2, parsed.size)

    assertEquals("01. Somoy TV HD", parsed[0].name)
    assertEquals("News", parsed[0].group)
    assertEquals("https://img.example/1.png", parsed[0].logo)
    assertEquals("https://stream.example.com/somoy/index.m3u8", parsed[0].url)
    assertEquals("CustomUA", parsed[0].userAgent)
    assertEquals("https://ref.example", parsed[0].referer)
    assertEquals("somoy", parsed[0].normKey)

    assertEquals("T Sports Live", parsed[1].name)
    assertEquals("Sports", parsed[1].group)
    assertEquals("https://stream.example.com/tsports.m3u8", parsed[1].url)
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
}
