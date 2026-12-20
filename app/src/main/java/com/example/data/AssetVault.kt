package com.example.data

import android.content.Context
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object AssetVault {
  private const val HEADER_SIZE = 20 // 4-byte magic + 16-byte IV
  private val MAGIC = byteArrayOf('R'.code.toByte(), 'R'.code.toByte(), 'V'.code.toByte(), '1'.code.toByte())

  private val MASK =
    byteArrayOf(
      93, -105, -18, -56, 115, -81, 26, -104,
      -20, -12, -48, 23, 1, -80, -106, -123,
      11, -27, -14, 88, -26, -124, 19, 26,
      -14, -16, 85, 18, -85, -21, 30, 57,
    )

  private val SEALED =
    byteArrayOf(
      -116, 124, -86, 25, 99, 35, 64, 114,
      -67, 30, -59, -84, 81, 69, -5, 109,
      -77, -101, 62, -82, 126, -115, 92, -66,
      117, -98, 30, 56, -66, -1, -58, 45,
    )

  private val HEAD_CLOSE_REGEX = Regex("</head>", RegexOption.IGNORE_CASE)

  fun assetFileNameFor(mode: AppMode): String =
    when (mode) {
      AppMode.MOBILE -> "rm.dat"
      AppMode.TV -> "rt.dat"
    }

  fun baseUrlFor(mode: AppMode): String =
    when (mode) {
      AppMode.MOBILE -> "file:///android_asset/mobile.html"
      AppMode.TV -> "file:///android_asset/tv.html"
    }

  private fun deriveKey(): ByteArray {
    val out = ByteArray(MASK.size)
    for (i in MASK.indices) {
      out[i] = (MASK[i].toInt() xor SEALED[i].toInt()).toByte()
    }
    return out
  }

  fun loadHtml(context: Context, mode: AppMode): String {
    val blob = context.assets.open(assetFileNameFor(mode)).use { it.readBytes() }
    return decryptToString(blob)
  }

  internal fun decryptToString(blob: ByteArray): String {
    require(blob.size > HEADER_SIZE) { "Corrupt protected asset" }
    for (i in MAGIC.indices) {
      require(blob[i] == MAGIC[i]) { "Invalid asset header" }
    }
    val iv = blob.copyOfRange(MAGIC.size, HEADER_SIZE)
    val cipherBytes = blob.copyOfRange(HEADER_SIZE, blob.size)
    val keyBytes = deriveKey()
    val plainCompressed =
      try {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
        cipher.doFinal(cipherBytes)
      } finally {
        keyBytes.fill(0)
      }
    return GZIPInputStream(ByteArrayInputStream(plainCompressed)).use { gz ->
      gz.readBytes().toString(Charsets.UTF_8)
    }
  }

  fun injectSafeAreaInsets(
    html: String,
    topDp: Int,
    bottomDp: Int,
    leftDp: Int,
    rightDp: Int,
  ): String {
    val styleTag =
      "<style id=\"rr-init-insets\">:root{--rr-sat:${topDp}px;--rr-sab:${bottomDp}px;--rr-sal:${leftDp}px;--rr-sar:${rightDp}px;}</style>"
    val match = HEAD_CLOSE_REGEX.find(html) ?: return styleTag + html
    return html.substring(0, match.range.first) + styleTag + html.substring(match.range.first)
  }
}
