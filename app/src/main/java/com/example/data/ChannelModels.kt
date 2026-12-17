package com.example.data

import androidx.compose.ui.graphics.Color

data class ChannelItem(
  val id: String,
  val name: String,
  val logo: String,
  val group: String,
  val url: String,
  val userAgent: String = "",
  val referer: String = "",
  val normKey: String,
)

data class CategoryItem(
  val name: String,
  val count: Int,
)

enum class AspectRatioOption(val label: String) {
  FIT("16:9"),
  RATIO_4_3("4:3"),
  FILL("FILL"),
  ZOOM("ZOOM"),
  STRETCH("STRETCH");

  fun next(): AspectRatioOption {
    val vals = entries
    return vals[(ordinal + 1) % vals.size]
  }
}

enum class AppLanguage(val code: String) {
  BN("bn"),
  EN("en");

  companion object {
    fun fromCode(code: String?): AppLanguage =
      entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: BN
  }
}

data class MobileThemePreset(
  val id: String,
  val title: String,
  val accent: Color,
  val accentDeep: Color,
  val bg: Color,
) {
  companion object {
    val PRESETS =
      listOf(
        MobileThemePreset("ruby", "Ruby Night", Color(0xFFFF4B3A), Color(0xFFC92424), Color(0xFF050406)),
        MobileThemePreset("ocean", "Ocean Aurora", Color(0xFF22D3EE), Color(0xFF0284C7), Color(0xFF03070B)),
        MobileThemePreset("violet", "Violet Dream", Color(0xFFA78BFA), Color(0xFF7C3AED), Color(0xFF06040B)),
        MobileThemePreset("forest", "Emerald Forest", Color(0xFF34D399), Color(0xFF059669), Color(0xFF030705)),
        MobileThemePreset("sunset", "Sunset Blaze", Color(0xFFFB923C), Color(0xFFEA580C), Color(0xFF080403)),
        MobileThemePreset("rose", "Rose Gold", Color(0xFFF472B6), Color(0xFFBE185D), Color(0xFF080408)),
        MobileThemePreset("amoled", "AMOLED Black", Color(0xFF60A5FA), Color(0xFF2563EB), Color(0xFF000000)),
        MobileThemePreset("gold", "Golden Royal", Color(0xFFFBBF24), Color(0xFFD97706), Color(0xFF080602)),
      )

    fun byId(id: String?): MobileThemePreset =
      PRESETS.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: PRESETS.first()
  }
}

object M3uParser {
  private val ATTR_REGEX = Regex("""([\w-]+)\s*=\s*"([^"]*)"""")
  private val ATTR_SINGLE_REGEX = Regex("""([\w-]+)\s*=\s*'([^']*)'""")
  private val LEADING_INDEX_REGEX = Regex("""^\s*\d{1,4}\s*[.\-)\]_:|]\s*""")
  private val BRACKETS_REGEX = Regex("""[\[\(\{][^\]\)\}]*[\]\)\}]""")
  private val NOISE_WORDS_REGEX =
    Regex(
      """\b(tv|hd|sd|fhd|uhd|4k|1080p|720p|480p|360p|live|channel|channels|new|official|online|bangla|bd|bangladesh|hq|backup|alt|ch|stream|server|plus|the|bn)\b""",
      RegexOption.IGNORE_CASE,
    )
  private val NON_ALNUM_REGEX = Regex("""[^a-z0-9\u0980-\u09ff]+""")

  fun looksLikePlaylist(text: String?): Boolean {
    if (text.isNullOrBlank()) return false
    return text.contains("#EXTINF", ignoreCase = true) ||
      text.contains("#EXTM3U", ignoreCase = true) ||
      text.contains("://")
  }

  fun parse(rawText: String): List<ChannelItem> {
    if (rawText.isBlank()) return emptyList()
    val clean = rawText.removePrefix("\uFEFF")
    val out = ArrayList<ChannelItem>(512)
    val seenIds = HashSet<String>(512)
    val normCounts = HashMap<String, Int>(512)

    var pendingName = ""
    var pendingLogo = ""
    var pendingGroup = ""
    var extGrp = ""
    var pendingUa = ""
    var pendingRef = ""
    var hasMeta = false

    for (rawLine in clean.lineSequence()) {
      val line = rawLine.trim()
      if (line.isEmpty()) continue

      when {
        line.startsWith("#EXTINF", ignoreCase = true) -> {
          val attrs = HashMap<String, String>(6)
          ATTR_REGEX.findAll(line).forEach { m ->
            attrs[m.groupValues[1].lowercase()] = m.groupValues[2].trim()
          }
          ATTR_SINGLE_REGEX.findAll(line).forEach { m ->
            val key = m.groupValues[1].lowercase()
            if (!attrs.containsKey(key)) attrs[key] = m.groupValues[2].trim()
          }
          val commaIdx = findTitleCommaIndex(line)
          var title = if (commaIdx >= 0) line.substring(commaIdx + 1).trim() else ""
          if (title.isEmpty() || title.startsWith("#")) {
            title = attrs["tvg-name"].orEmpty()
          }
          pendingName = title
          pendingLogo = attrs["tvg-logo"].orEmpty()
          pendingGroup = attrs["group-title"].orEmpty().ifBlank { extGrp.ifBlank { "General" } }
          hasMeta = true
        }
        line.startsWith("#EXTGRP:", ignoreCase = true) -> {
          extGrp = line.substringAfter(':').trim()
        }
        line.startsWith("#EXTVLCOPT:http-user-agent=", ignoreCase = true) -> {
          pendingUa = line.substringAfter('=').trim()
        }
        line.startsWith("#EXTVLCOPT:http-referrer=", ignoreCase = true) ||
          line.startsWith("#EXTVLCOPT:http-referer=", ignoreCase = true) -> {
          pendingRef = line.substringAfter('=').trim()
        }
        line.startsWith("#") -> {
          // Ignore other comment directives
        }
        else -> {
          if (hasMeta || line.contains("://")) {
            val parts = line.split('|', limit = 2)
            val url = parts[0].trim()
            if (url.contains("://")) {
              var ua = pendingUa
              var ref = pendingRef
              if (parts.size > 1) {
                parts[1].split('&').forEach { kv ->
                  val idx = kv.indexOf('=')
                  if (idx > 0) {
                    val k = kv.substring(0, idx).trim().lowercase()
                    val v = kv.substring(idx + 1).trim()
                    if (k == "user-agent" && ua.isBlank()) ua = v
                    else if ((k == "referer" || k == "referrer") && ref.isBlank()) ref = v
                  }
                }
              }
              val finalName =
                pendingName.ifBlank {
                  url.substringAfterLast('/').substringBefore('?').ifBlank { "Channel ${out.size + 1}" }
                }
              val finalGroup = pendingGroup.ifBlank { extGrp.ifBlank { "General" } }
              var id = stableHash(finalName + "|" + url)
              while (!seenIds.add(id)) {
                id += "x"
              }
              val baseNorm = normalizeKey(finalName)
              val count = (normCounts[baseNorm] ?: 0) + 1
              normCounts[baseNorm] = count
              val uniqueNorm = if (count > 1) "$baseNorm~$count" else baseNorm

              out.add(
                ChannelItem(
                  id = id,
                  name = finalName,
                  logo = pendingLogo,
                  group = finalGroup,
                  url = url,
                  userAgent = ua,
                  referer = ref,
                  normKey = uniqueNorm,
                ),
              )
            }
            pendingName = ""
            pendingLogo = ""
            pendingGroup = ""
            pendingUa = ""
            pendingRef = ""
            hasMeta = false
          }
        }
      }
    }
    return out
  }

  private fun findTitleCommaIndex(line: String): Int {
    var inDouble = false
    var inSingle = false
    var lastComma = -1
    for (i in line.indices) {
      val ch = line[i]
      when {
        ch == '"' && !inSingle -> inDouble = !inDouble
        ch == '\'' && !inDouble -> inSingle = !inSingle
        ch == ',' && !inDouble && !inSingle -> lastComma = i
      }
    }
    return lastComma
  }

  fun normalizeKey(name: String): String {
    val stripped = LEADING_INDEX_REGEX.replace(name, "").lowercase()
    val noBrackets = BRACKETS_REGEX.replace(stripped, " ")
    val noNoise = NOISE_WORDS_REGEX.replace(noBrackets, " ")
    val compact = NON_ALNUM_REGEX.replace(noNoise, "")
    return compact.ifBlank { NON_ALNUM_REGEX.replace(stripped, "").ifBlank { stripped.trim() } }
  }

  private fun stableHash(input: String): String {
    var h = 5381L
    for (ch in input) {
      h = ((h shl 5) + h + ch.code) and 0xFFFFFFFFL
    }
    return h.toString(36)
  }
}
