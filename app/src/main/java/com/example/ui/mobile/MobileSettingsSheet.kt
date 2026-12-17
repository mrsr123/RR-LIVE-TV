package com.example.ui.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppLanguage
import com.example.data.MobileThemePreset
import com.example.ui.RrUiState
import com.example.ui.theme.RrAmber
import com.example.ui.theme.RrTextMuted

@Composable
fun MobileSettingsTab(
  state: RrUiState,
  onOpenCustomUrl: () -> Unit,
  onPickM3uFile: () -> Unit,
  onResetDefaultPlaylist: () -> Unit,
  onLanguageChange: (AppLanguage) -> Unit,
  onToggleAutoPlay: (Boolean) -> Unit,
  onSwitchMode: () -> Unit,
  onSelectTheme: (String) -> Unit,
  onRequestClearData: () -> Unit,
  onOpenTelegram: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val bn = state.language == AppLanguage.BN
  val accent = state.activeTheme.accent

  Column(
    modifier =
      modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 14.dp, vertical = 12.dp)
        .testTag("mobile_settings_list"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Text(
      text = if (bn) "প্লেলিস্ট ও সোর্স" else "PLAYLIST & SOURCE",
      style = MaterialTheme.typography.labelSmall,
      color = accent,
      modifier = Modifier.padding(horizontal = 4.dp),
    )

    SettingsActionCard(
      title = if (bn) "কাস্টম M3U লিংক যুক্ত করুন" else "Custom M3U Playlist URL",
      subtitle =
        state.customPlaylistUrl.ifBlank {
          if (bn) "যেকোনো লাইভ .m3u / .m3u8 লিংক" else "Load your own .m3u or .m3u8 URL"
        },
      iconRes = R.drawable.ic_link,
      accent = accent,
      onClick = onOpenCustomUrl,
      testTag = "mobile_settings_custom_url",
    )

    SettingsActionCard(
      title = if (bn) "M3U ফাইল আপলোড করুন" else "Open Local M3U File",
      subtitle =
        state.customPlaylistFileName.ifBlank {
          if (bn) "ডিভাইস থেকে প্লেলিস্ট ফাইল নির্বাচন" else "Pick .m3u / .m3u8 from device storage"
        },
      iconRes = R.drawable.ic_upload,
      accent = accent,
      onClick = onPickM3uFile,
      testTag = "mobile_settings_pick_file",
    )

    SettingsActionCard(
      title = if (bn) "ডিফল্ট প্লেলিস্ট রিসেট" else "Reset Default Playlist",
      subtitle =
        if (bn) "বর্তমান সোর্স: ${state.playlistSourceLabel.ifBlank { "Live Sync" }}"
        else "Active source: ${state.playlistSourceLabel.ifBlank { "Live Sync" }}",
      useVectorRefresh = true,
      accent = accent,
      onClick = onResetDefaultPlaylist,
      testTag = "mobile_settings_reset_playlist",
    )

    Spacer(modifier = Modifier.height(4.dp))
    Text(
      text = if (bn) "অ্যাপ ও মোড সেটিংস" else "APP & PLAYBACK",
      style = MaterialTheme.typography.labelSmall,
      color = accent,
      modifier = Modifier.padding(horizontal = 4.dp),
    )

    SettingsActionCard(
      title = if (bn) "অ্যাপ মোড পরিবর্তন (মোবাইল / টিভি)" else "Switch App Mode (Mobile / TV)",
      subtitle =
        if (bn) "বর্তমান: মোবাইল মোড — টিভি মোডে যেতে ট্যাপ করুন"
        else "Current: Mobile Mode — tap to switch to TV Mode",
      iconRes = R.drawable.ic_tv,
      accent = RrAmber,
      onClick = onSwitchMode,
      testTag = "mobile_settings_switch_mode",
    )

    Surface(
      shape = RoundedCornerShape(16.dp),
      color = Color.White.copy(alpha = 0.05f),
      border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = if (bn) "ভাষা / Language" else "Language",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
          )
          Text(
            text = if (bn) "বাংলা বা English নির্বাচন করুন" else "Choose Bangla or English",
            style = MaterialTheme.typography.bodyMedium,
            color = RrTextMuted,
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          LanguageChip(
            label = "বাংলা",
            selected = state.language == AppLanguage.BN,
            accent = accent,
            onClick = { onLanguageChange(AppLanguage.BN) },
            testTag = "lang_bn_chip",
          )
          LanguageChip(
            label = "EN",
            selected = state.language == AppLanguage.EN,
            accent = accent,
            onClick = { onLanguageChange(AppLanguage.EN) },
            testTag = "lang_en_chip",
          )
        }
      }
    }

    Surface(
      shape = RoundedCornerShape(16.dp),
      color = Color.White.copy(alpha = 0.05f),
      border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = if (bn) "অটো প্লে" else "Auto Play on Launch",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
          )
          Text(
            text = if (bn) "অ্যাপ চালু হলে সরাসরি প্লে হবে" else "Play last channel automatically",
            style = MaterialTheme.typography.bodyMedium,
            color = RrTextMuted,
          )
        }
        Switch(
          checked = state.autoPlay,
          onCheckedChange = onToggleAutoPlay,
          colors =
            SwitchDefaults.colors(
              checkedThumbColor = Color.White,
              checkedTrackColor = accent,
              uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
            ),
          modifier = Modifier.testTag("mobile_autoplay_switch"),
        )
      }
    }

    Surface(
      shape = RoundedCornerShape(16.dp),
      color = Color.White.copy(alpha = 0.05f),
      border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = if (bn) "থিম রঙ (৮টি প্রিসেট)" else "App Theme",
          style = MaterialTheme.typography.titleMedium,
          color = Color.White,
        )
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          MobileThemePreset.PRESETS.forEach { preset ->
            val selected = preset.id == state.themeId
            Box(
              modifier =
                Modifier
                  .size(48.dp)
                  .clip(CircleShape)
                  .background(preset.accent.copy(alpha = 0.22f))
                  .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) Color.White else preset.accent.copy(alpha = 0.6f),
                    shape = CircleShape,
                  )
                  .clickable { onSelectTheme(preset.id) }
                  .testTag("theme_preset_${preset.id}"),
              contentAlignment = Alignment.Center,
            ) {
              Box(
                modifier =
                  Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(preset.accent),
              )
            }
          }
        }
      }
    }

    SettingsActionCard(
      title = if (bn) "টেলিগ্রামে যুক্ত হোন (@rrlivetv)" else "Join Telegram (@rrlivetv)",
      subtitle = if (bn) "নতুন চ্যানেল আপডেট ও সাপোর্ট" else "Updates, support & announcements",
      iconRes = R.drawable.ic_open_in_new,
      accent = accent,
      onClick = onOpenTelegram,
      testTag = "mobile_settings_telegram",
    )

    SettingsActionCard(
      title = if (bn) "অ্যাপ ডেটা মুছে ফেলুন" else "Clear App Data",
      subtitle = if (bn) "পছন্দ ও ক্যাশ রিসেট করুন" else "Reset favorites, recents & cache",
      useVectorDelete = true,
      accent = Color(0xFFEF4444),
      onClick = onRequestClearData,
      testTag = "mobile_settings_clear_data",
    )

    Spacer(modifier = Modifier.height(6.dp))
    Text(
      text = "MOBILE VERSION • v1.0.5",
      style = MaterialTheme.typography.labelSmall,
      color = RrTextMuted.copy(alpha = 0.7f),
      modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 24.dp),
    )
  }
}

@Composable
private fun SettingsActionCard(
  title: String,
  subtitle: String,
  accent: Color,
  onClick: () -> Unit,
  testTag: String,
  iconRes: Int = 0,
  useVectorRefresh: Boolean = false,
  useVectorDelete: Boolean = false,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = Color.White.copy(alpha = 0.05f),
    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
    modifier =
      Modifier
        .fillMaxWidth()
        .heightIn(min = 60.dp)
        .clip(RoundedCornerShape(16.dp))
        .clickable(onClick = onClick)
        .testTag(testTag),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Box(
        modifier =
          Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(accent.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
      ) {
        when {
          useVectorRefresh ->
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = null,
              tint = accent,
              modifier = Modifier.size(21.dp),
            )
          useVectorDelete ->
            Icon(
              imageVector = Icons.Rounded.Delete,
              contentDescription = null,
              tint = accent,
              modifier = Modifier.size(21.dp),
            )
          iconRes != 0 ->
            Icon(
              painter = painterResource(id = iconRes),
              contentDescription = null,
              tint = accent,
              modifier = Modifier.size(21.dp),
            )
        }
      }

      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodyMedium,
          color = RrTextMuted,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun LanguageChip(
  label: String,
  selected: Boolean,
  accent: Color,
  onClick: () -> Unit,
  testTag: String,
) {
  Surface(
    shape = CircleShape,
    color = if (selected) accent else Color.White.copy(alpha = 0.08f),
    border = BorderStroke(1.dp, if (selected) Color.White.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.14f)),
    modifier =
      Modifier
        .heightIn(min = 48.dp)
        .clip(CircleShape)
        .clickable(onClick = onClick)
        .testTag(testTag),
  ) {
    Box(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        color = Color.White,
      )
    }
  }
}
