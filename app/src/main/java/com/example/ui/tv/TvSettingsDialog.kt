package com.example.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppLanguage
import com.example.ui.RrUiState
import com.example.ui.theme.RrAmber
import com.example.ui.theme.RrCrimson
import com.example.ui.theme.RrGlassBorder
import com.example.ui.theme.RrGold
import com.example.ui.theme.RrObsidianCard
import com.example.ui.theme.RrTextMuted

private fun isTvOkKey(event: KeyEvent): Boolean =
  event.type == KeyEventType.KeyUp &&
    (event.key == Key.DirectionCenter ||
      event.key == Key.Enter ||
      event.key == Key.NumPadEnter)

@Composable
fun TvSettingsDialog(
  state: RrUiState,
  onOpenCustomUrl: () -> Unit,
  onPickM3uFile: () -> Unit,
  onResetDefaultPlaylist: () -> Unit,
  onCycleRatio: () -> Unit,
  onToggleLanguage: () -> Unit,
  onSwitchMode: () -> Unit,
  onOpenTelegram: () -> Unit,
  onRequestClearData: () -> Unit,
  onDismiss: () -> Unit,
) {
  BackHandler(enabled = true) { onDismiss() }

  val bn = state.language == AppLanguage.BN
  val firstFocus = remember { FocusRequester() }
  LaunchedEffect(Unit) {
    firstFocus.requestFocus()
  }

  Box(
    modifier =
      Modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = 0.78f))
        .safeDrawingPadding()
        .clickable(onClick = onDismiss)
        .padding(20.dp)
        .onKeyEvent { ev ->
          if (ev.type == KeyEventType.KeyUp && ev.key == Key.Back) {
            onDismiss()
            true
          } else {
            false
          }
        }
        .testTag("tv_settings_dialog"),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = RoundedCornerShape(24.dp),
      color = RrObsidianCard.copy(alpha = 0.98f),
      border = BorderStroke(1.5.dp, RrCrimson.copy(alpha = 0.7f)),
      shadowElevation = 24.dp,
      modifier =
        Modifier
          .widthIn(max = 520.dp)
          .fillMaxWidth()
          .clickable(enabled = false, onClick = {}),
    ) {
      Column(
        modifier =
          Modifier
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column {
            Text(
              text = if (bn) "টিভি সেটিংস" else "TV Settings",
              style = MaterialTheme.typography.headlineMedium,
              color = Color.White,
            )
            Text(
              text = "TV VERSION • v1.0.5 • ${state.channels.size} Channels",
              style = MaterialTheme.typography.labelSmall,
              color = RrAmber,
            )
          }

          var closeFocused by remember { mutableStateOf(false) }
          Box(
            modifier =
              Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (closeFocused) RrGold else Color.White.copy(alpha = 0.1f))
                .onFocusChanged { closeFocused = it.isFocused }
                .focusable()
                .onKeyEvent { ev ->
                  if (isTvOkKey(ev)) {
                    onDismiss()
                    true
                  } else {
                    false
                  }
                }
                .clickable(onClick = onDismiss)
                .testTag("tv_settings_close"),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = "Close Settings",
              tint = if (closeFocused) Color.Black else Color.White,
            )
          }
        }

        Spacer(modifier = Modifier.height(2.dp))

        TvSettingRow(
          title = if (bn) "অ্যাপ মোড পরিবর্তন (মোবাইল / টিভি)" else "Switch App Mode (Mobile / TV)",
          subtitle = if (bn) "মোবাইল বা টিভি ইন্টারফেস বেছে নিন" else "Switch between Mobile & TV UI",
          iconRes = R.drawable.ic_smartphone,
          badge = "TV",
          onClick = {
            onDismiss()
            onSwitchMode()
          },
          modifier = Modifier.focusRequester(firstFocus).testTag("tv_setting_switch_mode"),
        )

        TvSettingRow(
          title = if (bn) "স্ক্রিন রেশিও (Ratio)" else "Aspect Ratio",
          subtitle = if (bn) "ভিডিও ফিট / জুম পরিবর্তন" else "Cycle fit, 4:3, fill, zoom, stretch",
          iconRes = R.drawable.ic_aspect_ratio,
          badge = state.aspectRatio.label,
          onClick = onCycleRatio,
          modifier = Modifier.testTag("tv_setting_ratio"),
        )

        TvSettingRow(
          title = if (bn) "কাস্টম M3U লিংক" else "Custom M3U Link",
          subtitle = state.customPlaylistUrl.ifBlank { if (bn) "নতুন প্লেলিস্ট URL দিন" else "Enter custom playlist URL" },
          iconRes = R.drawable.ic_link,
          onClick = {
            onDismiss()
            onOpenCustomUrl()
          },
          modifier = Modifier.testTag("tv_setting_custom_url"),
        )

        TvSettingRow(
          title = if (bn) "M3U ফাইল আপলোড" else "Upload M3U File",
          subtitle = state.customPlaylistFileName.ifBlank { if (bn) "স্টোরেজ থেকে ফাইল খুলুন" else "Pick .m3u from device" },
          iconRes = R.drawable.ic_upload,
          onClick = {
            onDismiss()
            onPickM3uFile()
          },
          modifier = Modifier.testTag("tv_setting_upload_file"),
        )

        TvSettingRow(
          title = if (bn) "ডিফল্ট প্লেলিস্ট রিসেট" else "Reset Default Playlist",
          subtitle = state.playlistSourceLabel.ifBlank { "Live Sync" },
          useRefreshIcon = true,
          onClick = {
            onResetDefaultPlaylist()
            onDismiss()
          },
          modifier = Modifier.testTag("tv_setting_reset_playlist"),
        )

        TvSettingRow(
          title = if (bn) "ভাষা (Language)" else "Language",
          subtitle = if (bn) "বাংলা / English পরিবর্তন" else "Switch Bangla / English",
          iconRes = R.drawable.ic_category,
          badge = if (bn) "বাংলা" else "EN",
          onClick = onToggleLanguage,
          modifier = Modifier.testTag("tv_setting_language"),
        )

        TvSettingRow(
          title = if (bn) "টেলিগ্রাম (@rrlivetv)" else "Join Telegram (@rrlivetv)",
          subtitle = if (bn) "অফিসিয়াল সাপোর্ট চ্যানেল" else "Official updates & support",
          iconRes = R.drawable.ic_open_in_new,
          onClick = onOpenTelegram,
          modifier = Modifier.testTag("tv_setting_telegram"),
        )

        TvSettingRow(
          title = if (bn) "অ্যাপ ডেটা মুছে ফেলুন" else "Clear App Data",
          subtitle = if (bn) "পছন্দ ও ক্যাশ রিসেট" else "Reset favorites & saved preferences",
          useDeleteIcon = true,
          onClick = {
            onDismiss()
            onRequestClearData()
          },
          modifier = Modifier.testTag("tv_setting_clear_data"),
        )
      }
    }
  }
}

@Composable
private fun TvSettingRow(
  title: String,
  subtitle: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  iconRes: Int = 0,
  badge: String? = null,
  useRefreshIcon: Boolean = false,
  useDeleteIcon: Boolean = false,
) {
  var focused by remember { mutableStateOf(false) }
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = if (focused) RrCrimson.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.06f),
    border =
      BorderStroke(
        width = if (focused) 2.5.dp else 1.dp,
        color = if (focused) RrGold else RrGlassBorder.copy(alpha = 0.3f),
      ),
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = 58.dp)
        .clip(RoundedCornerShape(14.dp))
        .onFocusChanged { focused = it.isFocused }
        .focusable()
        .onKeyEvent { ev ->
          if (isTvOkKey(ev)) {
            onClick()
            true
          } else {
            false
          }
        }
        .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      when {
        useRefreshIcon ->
          Icon(
            Icons.Rounded.Refresh,
            contentDescription = null,
            tint = if (focused) RrGold else Color.White,
            modifier = Modifier.size(22.dp),
          )
        useDeleteIcon ->
          Icon(
            Icons.Rounded.Delete,
            contentDescription = null,
            tint = if (focused) RrGold else RrCrimson,
            modifier = Modifier.size(22.dp),
          )
        iconRes != 0 ->
          Icon(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            tint = if (focused) RrGold else Color.White,
            modifier = Modifier.size(22.dp),
          )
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

      if (!badge.isNullOrBlank()) {
        Surface(
          shape = CircleShape,
          color = if (focused) RrGold else RrCrimson.copy(alpha = 0.28f),
        ) {
          Text(
            text = badge,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = if (focused) Color.Black else Color.White,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          )
        }
      }
    }
  }
}
