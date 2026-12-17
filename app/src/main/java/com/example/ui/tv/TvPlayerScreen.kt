package com.example.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppLanguage
import com.example.data.ChannelItem
import com.example.player.RrPlayerController
import com.example.ui.RrUiState
import com.example.ui.components.ChannelLogoBox
import com.example.ui.components.ConfirmClearDialog
import com.example.ui.components.CustomUrlDialog
import com.example.ui.components.NativeVideoSurface
import com.example.ui.components.PlayerStatusOverlay
import com.example.ui.components.RrToastBanner
import com.example.ui.theme.RrCrimson
import com.example.ui.theme.RrGlassBorder
import com.example.ui.theme.RrGold
import com.example.ui.theme.RrObsidianCard
import com.example.ui.theme.RrTextMuted
import kotlinx.coroutines.delay

@Composable
fun TvPlayerScreen(
  state: RrUiState,
  playerController: RrPlayerController,
  onSelectChannel: (ChannelItem) -> Unit,
  onNextChannel: () -> Unit,
  onPrevChannel: () -> Unit,
  onRefreshCurrent: () -> Unit,
  onCycleRatio: () -> Unit,
  onToggleFavorite: (ChannelItem) -> Unit,
  onSelectCategory: (String) -> Unit,
  onSearchQueryChange: (String) -> Unit,
  onRefreshPlaylist: () -> Unit,
  onOpenCustomUrl: (String) -> Unit,
  onPickM3uFile: () -> Unit,
  onResetDefaultPlaylist: () -> Unit,
  onToggleLanguage: () -> Unit,
  onSwitchMode: () -> Unit,
  onClearAllData: () -> Unit,
  onOpenTelegram: () -> Unit,
  onRootBackPressed: () -> Unit,
) {
  var showChannelsDrawer by remember { mutableStateOf(false) }
  var showCategoriesDrawer by remember { mutableStateOf(false) }
  var showSettingsDialog by remember { mutableStateOf(false) }
  var showCustomUrlDialog by remember { mutableStateOf(false) }
  var showClearConfirm by remember { mutableStateOf(false) }
  var showTouchBar by remember { mutableStateOf(false) }
  var showChannelToast by remember { mutableStateOf(false) }
  var channelToastToken by remember { mutableIntStateOf(0) }

  val rootFocusRequester = remember { FocusRequester() }
  val anyModalOpen =
    showChannelsDrawer ||
      showCategoriesDrawer ||
      showSettingsDialog ||
      showCustomUrlDialog ||
      showClearConfirm

  LaunchedEffect(anyModalOpen) {
    if (!anyModalOpen) {
      runCatching { rootFocusRequester.requestFocus() }
    }
  }

  LaunchedEffect(state.currentChannel?.id) {
    if (state.currentChannel != null) {
      showChannelToast = true
      channelToastToken += 1
    }
  }

  LaunchedEffect(channelToastToken) {
    if (showChannelToast) {
      delay(3_200L)
      showChannelToast = false
    }
  }

  LaunchedEffect(showTouchBar) {
    if (showTouchBar) {
      delay(4_500L)
      showTouchBar = false
    }
  }

  // Strictly closes the topmost open popup/drawer on the very first Back press
  BackHandler(enabled = true) {
    when {
      showCustomUrlDialog -> showCustomUrlDialog = false
      showClearConfirm -> showClearConfirm = false
      showSettingsDialog -> showSettingsDialog = false
      showCategoriesDrawer -> showCategoriesDrawer = false
      showChannelsDrawer -> showChannelsDrawer = false
      else -> onRootBackPressed()
    }
  }

  Box(
    modifier =
      Modifier
        .fillMaxSize()
        .background(Color.Black)
        .focusRequester(rootFocusRequester)
        .focusable()
        .onKeyEvent { ev ->
          if (ev.type != KeyEventType.KeyDown || anyModalOpen) return@onKeyEvent false
          when (ev.key) {
            Key.DirectionUp, Key.ChannelUp -> {
              onNextChannel()
              true
            }
            Key.DirectionDown, Key.ChannelDown -> {
              onPrevChannel()
              true
            }
            Key.DirectionLeft, Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
              showChannelsDrawer = true
              true
            }
            Key.DirectionRight -> {
              showCategoriesDrawer = true
              true
            }
            Key.Menu, Key.Info, Key.Settings -> {
              showSettingsDialog = true
              true
            }
            else -> false
          }
        }
        .pointerInput(anyModalOpen) {
          detectTapGestures(
            onTap = {
              if (!anyModalOpen) {
                showTouchBar = !showTouchBar
              }
            },
          )
        }
        .testTag("tv_player_screen"),
  ) {
    NativeVideoSurface(
      playerController = playerController,
      aspectRatio = state.aspectRatio,
      modifier = Modifier.fillMaxSize(),
    )

    PlayerStatusOverlay(
      playback = state.playback,
      isOffline = state.isDeviceOffline,
      language = state.language,
      channelName = state.currentChannel?.name.orEmpty(),
      accent = RrCrimson,
      onRetry = onRefreshCurrent,
      onNext = onNextChannel,
    )

    // Bottom channel banner toast
    AnimatedVisibility(
      visible = showChannelToast && state.currentChannel != null && !showChannelsDrawer,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier =
        Modifier
          .align(Alignment.BottomStart)
          .safeDrawingPadding()
          .padding(start = 24.dp, bottom = 24.dp),
    ) {
      val ch = state.currentChannel
      if (ch != null) {
        val chNumber = (state.channels.indexOfFirst { it.id == ch.id } + 1).coerceAtLeast(1)
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = RrObsidianCard.copy(alpha = 0.92f),
          border = BorderStroke(1.2.dp, RrCrimson.copy(alpha = 0.65f)),
          shadowElevation = 16.dp,
          modifier = Modifier.widthIn(min = 240.dp, max = 420.dp),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            ChannelLogoBox(
              logoUrl = ch.logo,
              channelName = ch.name,
              size = 44.dp,
              accent = RrGold,
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "CH #${chNumber.toString().padStart(2, '0')} • ${ch.group}",
                style = MaterialTheme.typography.labelSmall,
                color = RrGold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = ch.name,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Surface(color = RrCrimson, shape = CircleShape) {
              Text(
                text = "LIVE",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
              )
            }
          }
        }
      }
    }

    // Touch quick-access pill bar (for phones/tablets running TV mode)
    AnimatedVisibility(
      visible = showTouchBar && !anyModalOpen,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier =
        Modifier
          .align(Alignment.BottomEnd)
          .safeDrawingPadding()
          .padding(end = 20.dp, bottom = 20.dp),
    ) {
      val bn = state.language == AppLanguage.BN
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = RrObsidianCard.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, RrGlassBorder.copy(alpha = 0.4f)),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          TvQuickPill(
            label = if (bn) "চ্যানেল" else "Channels",
            onClick = {
              showTouchBar = false
              showChannelsDrawer = true
            },
            testTag = "tv_quick_channels",
          ) { Icon(Icons.Rounded.List, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp)) }

          TvQuickPill(
            label = if (bn) "ক্যাটাগরি" else "Categories",
            onClick = {
              showTouchBar = false
              showCategoriesDrawer = true
            },
            testTag = "tv_quick_categories",
          ) { Icon(painterResource(R.drawable.ic_category), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp)) }

          TvQuickPill(
            label = state.aspectRatio.label,
            onClick = onCycleRatio,
            testTag = "tv_quick_ratio",
          ) { Icon(painterResource(R.drawable.ic_aspect_ratio), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp)) }

          TvQuickPill(
            label = if (bn) "সেটিংস" else "Settings",
            onClick = {
              showTouchBar = false
              showSettingsDialog = true
            },
            testTag = "tv_quick_settings",
          ) { Icon(Icons.Rounded.Settings, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp)) }
        }
      }
    }

    AnimatedVisibility(
      visible = showChannelsDrawer,
      enter = slideInHorizontally(initialOffsetX = { -it }) + fadeIn(),
      exit = slideOutHorizontally(targetOffsetX = { -it }) + fadeOut(),
    ) {
      TvChannelsDrawer(
        state = state,
        onSelectChannel = { ch ->
          onSelectChannel(ch)
          showChannelsDrawer = false
        },
        onToggleFavorite = onToggleFavorite,
        onSearchQueryChange = onSearchQueryChange,
        onShowAllChannels = { onSelectCategory("All") },
        onOpenCategories = {
          showChannelsDrawer = false
          showCategoriesDrawer = true
        },
        onOpenSettings = {
          showChannelsDrawer = false
          showSettingsDialog = true
        },
        onRetryPlaylist = onRefreshPlaylist,
        onDismiss = { showChannelsDrawer = false },
      )
    }

    AnimatedVisibility(
      visible = showCategoriesDrawer,
      enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
      exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
    ) {
      TvCategoriesDrawer(
        categories = state.categories,
        activeCategory = state.activeCategory,
        language = state.language,
        onSelectCategory = { cat ->
          onSelectCategory(cat)
          showCategoriesDrawer = false
          showChannelsDrawer = true
        },
        onDismiss = { showCategoriesDrawer = false },
      )
    }

    if (showSettingsDialog) {
      TvSettingsDialog(
        state = state,
        onOpenCustomUrl = { showCustomUrlDialog = true },
        onPickM3uFile = onPickM3uFile,
        onResetDefaultPlaylist = onResetDefaultPlaylist,
        onCycleRatio = onCycleRatio,
        onToggleLanguage = onToggleLanguage,
        onSwitchMode = onSwitchMode,
        onOpenTelegram = onOpenTelegram,
        onRequestClearData = { showClearConfirm = true },
        onDismiss = { showSettingsDialog = false },
      )
    }

    if (showCustomUrlDialog) {
      CustomUrlDialog(
        initialUrl = state.customPlaylistUrl,
        language = state.language,
        onSaveUrl = onOpenCustomUrl,
        onDismiss = { showCustomUrlDialog = false },
      )
    }

    if (showClearConfirm) {
      ConfirmClearDialog(
        language = state.language,
        onConfirm = onClearAllData,
        onDismiss = { showClearConfirm = false },
      )
    }

    RrToastBanner(
      message = state.toastMessage,
      accent = RrCrimson,
      modifier =
        Modifier
          .align(Alignment.TopCenter)
          .safeDrawingPadding()
          .padding(top = 18.dp),
    )
  }
}

@Composable
private fun TvQuickPill(
  label: String,
  onClick: () -> Unit,
  testTag: String,
  icon: @Composable () -> Unit,
) {
  Surface(
    shape = CircleShape,
    color = Color.White.copy(alpha = 0.1f),
    modifier =
      Modifier
        .heightIn(min = 48.dp)
        .clip(CircleShape)
        .clickable(onClick = onClick)
        .testTag(testTag),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      icon()
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = Color.White,
        maxLines = 1,
      )
    }
  }
}
