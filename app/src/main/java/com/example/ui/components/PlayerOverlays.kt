package com.example.ui.components

import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import coil.compose.SubcomposeAsyncImage
import com.example.R
import com.example.data.AppLanguage
import com.example.data.AspectRatioOption
import com.example.player.RrPlaybackState
import com.example.player.RrPlayerController
import com.example.ui.theme.RrAmber
import com.example.ui.theme.RrCrimson
import com.example.ui.theme.RrCrimsonDeep
import com.example.ui.theme.RrGlassBorder
import com.example.ui.theme.RrGold
import com.example.ui.theme.RrObsidianCard
import com.example.ui.theme.RrTextMuted

@Composable
fun NativeVideoSurface(
  playerController: RrPlayerController,
  aspectRatio: AspectRatioOption,
  modifier: Modifier = Modifier,
) {
  val frameModifier =
    when (aspectRatio) {
      AspectRatioOption.RATIO_4_3 ->
        modifier
          .fillMaxHeight()
          .aspectRatio(4f / 3f, matchHeightConstraintsFirst = true)
      else -> modifier.fillMaxSize()
    }

  Box(
    modifier = modifier.background(Color.Black),
    contentAlignment = Alignment.Center,
  ) {
    AndroidView(
      factory = { ctx ->
        val view =
          LayoutInflater.from(ctx).inflate(R.layout.rr_player_view, null, false) as PlayerView
        playerController.attachPlayerView(view)
        view
      },
      update = { view ->
        playerController.attachPlayerView(view)
      },
      modifier = frameModifier.testTag("native_video_surface"),
    )
  }
}

@Composable
fun ChannelLogoBox(
  logoUrl: String,
  channelName: String,
  size: Dp,
  accent: Color = RrCrimson,
  cornerRadius: Dp = 12.dp,
  modifier: Modifier = Modifier,
) {
  val initials =
    remember(channelName) {
      channelName
        .trim()
        .split(' ')
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifBlank { "TV" }
    }

  Box(
    modifier =
      modifier
        .size(size)
        .clip(RoundedCornerShape(cornerRadius))
        .background(
          Brush.linearGradient(
            colors = listOf(Color(0xFF1F1319), Color(0xFF0E080D)),
          ),
        )
        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(cornerRadius)),
    contentAlignment = Alignment.Center,
  ) {
    if (logoUrl.isNotBlank()) {
      SubcomposeAsyncImage(
        model = logoUrl,
        contentDescription = channelName,
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize().padding(4.dp),
        error = {
          Text(
            text = initials,
            color = accent,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.32f).sp,
            maxLines = 1,
          )
        },
      )
    } else {
      Text(
        text = initials,
        color = accent,
        fontWeight = FontWeight.Bold,
        fontSize = (size.value * 0.32f).sp,
        maxLines = 1,
      )
    }
  }
}

@Composable
fun PlayerStatusOverlay(
  playback: RrPlaybackState,
  isOffline: Boolean,
  language: AppLanguage,
  channelName: String,
  accent: Color,
  onRetry: () -> Unit,
  onNext: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val bn = language == AppLanguage.BN
  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.Center,
  ) {
    AnimatedVisibility(
      visible = playback.noSignalCountdownSec > 0 || (isOffline && !playback.isPlaying),
      enter = fadeIn(),
      exit = fadeOut(),
    ) {
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xEB10080C),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.55f)),
        modifier = Modifier.padding(16.dp).widthIn(max = 340.dp),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text =
              if (isOffline) {
                if (bn) "ইন্টারনেট সংযোগ নেই" else "No Internet Connection"
              } else {
                if (bn) "চ্যানেল চালু হচ্ছে না" else "No Signal / Stream Offline"
              },
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            textAlign = TextAlign.Center,
          )
          if (channelName.isNotBlank()) {
            Text(
              text = channelName,
              style = MaterialTheme.typography.bodyMedium,
              color = RrTextMuted,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          if (playback.noSignalCountdownSec > 0 && !isOffline) {
            Text(
              text =
                if (bn) "${playback.noSignalCountdownSec} সেকেন্ডে পরের চ্যানেল..."
                else "Switching in ${playback.noSignalCountdownSec}s...",
              style = MaterialTheme.typography.labelLarge,
              color = RrAmber,
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
              onClick = onRetry,
              border = BorderStroke(1.dp, RrGlassBorder),
              modifier = Modifier.heightIn(min = 48.dp).testTag("player_retry_button"),
            ) {
              Text(if (bn) "আবার চেষ্টা" else "Retry", color = Color.White)
            }
            Button(
              onClick = onNext,
              colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
              modifier = Modifier.heightIn(min = 48.dp).testTag("player_next_fallback_button"),
            ) {
              Text(if (bn) "পরের চ্যানেল" else "Next")
            }
          }
        }
      }
    }

    AnimatedVisibility(
      visible = playback.isBuffering && playback.noSignalCountdownSec == 0 && !isOffline,
      enter = fadeIn(),
      exit = fadeOut(),
    ) {
      Surface(
        shape = CircleShape,
        color = Color(0xAA0A0609),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
      ) {
        Box(
          modifier = Modifier.size(52.dp),
          contentAlignment = Alignment.Center,
        ) {
          CircularProgressIndicator(
            color = accent,
            strokeWidth = 3.dp,
            modifier = Modifier.size(28.dp),
          )
        }
      }
    }
  }
}

@Composable
fun RrToastBanner(
  message: String?,
  accent: Color = RrCrimson,
  modifier: Modifier = Modifier,
) {
  AnimatedVisibility(
    visible = !message.isNullOrBlank(),
    enter = fadeIn(),
    exit = fadeOut(),
    modifier = modifier,
  ) {
    Surface(
      shape = CircleShape,
      color = Color(0xE614090E),
      border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
      shadowElevation = 10.dp,
    ) {
      Text(
        text = message.orEmpty(),
        style = MaterialTheme.typography.labelLarge,
        color = Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
      )
    }
  }
}

@Composable
fun CustomUrlDialog(
  initialUrl: String,
  language: AppLanguage,
  onSaveUrl: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  BackHandler(enabled = true) { onDismiss() }
  val bn = language == AppLanguage.BN
  var text by remember(initialUrl) { mutableStateOf(initialUrl) }
  val fieldFocus = remember { FocusRequester() }
  LaunchedEffect(Unit) { fieldFocus.requestFocus() }

  Box(
    modifier =
      Modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = 0.78f))
        .clickable(onClick = onDismiss)
        .padding(20.dp)
        .testTag("custom_url_dialog"),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = RoundedCornerShape(22.dp),
      color = RrObsidianCard,
      border = BorderStroke(1.5.dp, RrCrimson.copy(alpha = 0.65f)),
      modifier =
        Modifier
          .widthIn(max = 460.dp)
          .fillMaxWidth()
          .clickable(enabled = false, onClick = {}),
    ) {
      Column(
        modifier = Modifier.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Image(
            painter = painterResource(id = R.drawable.rr_logo),
            contentDescription = null,
            modifier = Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)),
          )
          Text(
            text = if (bn) "কাস্টম M3U প্লেলিস্ট লিংক" else "Custom M3U Playlist URL",
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
          )
        }

        OutlinedTextField(
          value = text,
          onValueChange = { text = it },
          singleLine = true,
          placeholder = {
            Text(
              "https://example.com/playlist.m3u",
              color = RrTextMuted.copy(alpha = 0.65f),
            )
          },
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = RrGold,
              unfocusedBorderColor = RrGlassBorder,
              focusedTextColor = Color.White,
              unfocusedTextColor = Color.White,
              cursorColor = RrGold,
            ),
          modifier =
            Modifier
              .fillMaxWidth()
              .focusRequester(fieldFocus)
              .testTag("custom_url_input"),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedButton(
            onClick = onDismiss,
            border = BorderStroke(1.dp, RrGlassBorder),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("custom_url_cancel"),
          ) {
            Text(if (bn) "বাতিল" else "Cancel", color = Color.White)
          }

          var loadFocused by remember { mutableStateOf(false) }
          Button(
            onClick = {
              onSaveUrl(text.trim())
              onDismiss()
            },
            enabled = text.trim().isNotEmpty(),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = if (loadFocused) RrCrimson else RrCrimsonDeep,
                contentColor = Color.White,
              ),
            border = if (loadFocused) BorderStroke(2.dp, RrGold) else null,
            shape = RoundedCornerShape(14.dp),
            modifier =
              Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .onFocusChanged { loadFocused = it.isFocused }
                .focusable()
                .testTag("custom_url_save"),
          ) {
            Text(if (bn) "লোড করুন" else "Load Link")
          }
        }
      }
    }
  }
}

@Composable
fun ConfirmClearDialog(
  language: AppLanguage,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
) {
  BackHandler(enabled = true) { onDismiss() }
  val bn = language == AppLanguage.BN
  val cancelFocus = remember { FocusRequester() }
  LaunchedEffect(Unit) { cancelFocus.requestFocus() }

  Box(
    modifier =
      Modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = 0.78f))
        .clickable(onClick = onDismiss)
        .padding(20.dp)
        .testTag("confirm_clear_dialog"),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = RoundedCornerShape(22.dp),
      color = RrObsidianCard,
      border = BorderStroke(1.5.dp, RrCrimson.copy(alpha = 0.7f)),
      modifier =
        Modifier
          .widthIn(max = 400.dp)
          .fillMaxWidth()
          .clickable(enabled = false, onClick = {}),
    ) {
      Column(
        modifier = Modifier.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(
          text = if (bn) "অ্যাপ ডেটা মুছে ফেলবেন?" else "Clear App Data?",
          style = MaterialTheme.typography.titleLarge,
          color = Color.White,
        )
        Text(
          text =
            if (bn) "পছন্দের চ্যানেল, রিসেন্ট ও কাস্টম প্লেলিস্ট রিসেট হয়ে যাবে।"
            else "Favorites, recents, and custom playlist settings will be reset.",
          style = MaterialTheme.typography.bodyMedium,
          color = RrTextMuted,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedButton(
            onClick = onDismiss,
            border = BorderStroke(1.dp, RrGlassBorder),
            shape = RoundedCornerShape(14.dp),
            modifier =
              Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .focusRequester(cancelFocus)
                .testTag("confirm_clear_cancel"),
          ) {
            Text(if (bn) "না" else "Cancel", color = Color.White)
          }
          Button(
            onClick = {
              onConfirm()
              onDismiss()
            },
            colors = ButtonDefaults.buttonColors(containerColor = RrCrimsonDeep, contentColor = Color.White),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("confirm_clear_yes"),
          ) {
            Text(if (bn) "মুছুন" else "Clear")
          }
        }
      }
    }
  }
}
