package com.example.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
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
import com.example.ui.theme.RrTextMuted
import kotlin.math.abs
import kotlinx.coroutines.delay

private enum class MobileTab { HOME, CATEGORIES, FAVORITES, SETTINGS }

@Composable
fun MobilePlayerScreen(
  state: RrUiState,
  playerController: RrPlayerController,
  isFullscreen: Boolean,
  onFullscreenChanged: (Boolean) -> Unit,
  onSelectChannel: (ChannelItem) -> Unit,
  onNextChannel: () -> Unit,
  onPrevChannel: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onRefreshCurrent: () -> Unit,
  onCycleRatio: () -> Unit,
  onToggleFavorite: (ChannelItem) -> Unit,
  onSelectCategory: (String) -> Unit,
  onSearchQueryChange: (String) -> Unit,
  onToggleGridView: () -> Unit,
  onRefreshPlaylist: () -> Unit,
  onOpenCustomUrl: (String) -> Unit,
  onPickM3uFile: () -> Unit,
  onResetDefaultPlaylist: () -> Unit,
  onLanguageChange: (AppLanguage) -> Unit,
  onToggleAutoPlay: (Boolean) -> Unit,
  onSwitchMode: () -> Unit,
  onSelectTheme: (String) -> Unit,
  onClearAllData: () -> Unit,
  onOpenTelegram: () -> Unit,
  onRootBackPressed: () -> Unit,
) {
  var selectedTab by remember { mutableStateOf(MobileTab.HOME) }
  var showSearchBar by remember { mutableStateOf(false) }
  var showRecentsOnly by remember { mutableStateOf(false) }
  var showControlsOverlay by remember { mutableStateOf(false) }
  var showCustomUrlDialog by remember { mutableStateOf(false) }
  var showClearConfirm by remember { mutableStateOf(false) }
  var interactionCounter by remember { mutableIntStateOf(0) }

  LaunchedEffect(showControlsOverlay, interactionCounter) {
    if (showControlsOverlay) {
      delay(3_200L)
      showControlsOverlay = false
    }
  }

  BackHandler(enabled = true) {
    when {
      showCustomUrlDialog -> showCustomUrlDialog = false
      showClearConfirm -> showClearConfirm = false
      isFullscreen -> onFullscreenChanged(false)
      showSearchBar -> {
        showSearchBar = false
        onSearchQueryChange("")
      }
      selectedTab != MobileTab.HOME -> {
        selectedTab = MobileTab.HOME
        if (state.activeCategory == "Favorites") onSelectCategory("All")
      }
      else -> onRootBackPressed()
    }
  }

  val theme = state.activeTheme
  val accent = theme.accent
  val bn = state.language == AppLanguage.BN
  val swipeThresholdPx = with(LocalDensity.current) { 56.dp.toPx() }

  // Single persistent video player surface shared across Portrait, Landscape Split, & Fullscreen (0-lag!)
  val sharedVideoViewport = remember(playerController) {
    movableContentOf {
      Box(
        modifier =
          Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(isFullscreen) {
              detectTapGestures(
                onTap = {
                  showControlsOverlay = !showControlsOverlay
                  if (showControlsOverlay) interactionCounter += 1
                },
                onDoubleTap = {
                  onTogglePlayPause()
                  showControlsOverlay = true
                  interactionCounter += 1
                },
              )
            }
            .pointerInput(isFullscreen, swipeThresholdPx) {
              var totalX = 0f
              var totalY = 0f
              detectDragGestures(
                onDragStart = {
                  totalX = 0f
                  totalY = 0f
                },
                onDragCancel = {
                  totalX = 0f
                  totalY = 0f
                },
                onDragEnd = {
                  if (abs(totalY) > abs(totalX) && abs(totalY) > swipeThresholdPx) {
                    if (totalY < 0f && !isFullscreen) {
                      onFullscreenChanged(true)
                    } else if (totalY > 0f && isFullscreen) {
                      onFullscreenChanged(false)
                    }
                  } else if (abs(totalX) > abs(totalY) && abs(totalX) > swipeThresholdPx) {
                    if (totalX < 0f) onNextChannel() else onPrevChannel()
                  }
                },
              ) { change, dragAmount ->
                change.consume()
                totalX += dragAmount.x
                totalY += dragAmount.y
              }
            },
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
          accent = accent,
          onRetry = onRefreshCurrent,
          onNext = onNextChannel,
        )

        AnimatedVisibility(
          visible = showControlsOverlay || state.playback.isUserPaused,
          enter = fadeIn(),
          exit = fadeOut(),
          modifier = Modifier.fillMaxSize(),
        ) {
          MobilePlayerHudOverlay(
            state = state,
            isFullscreen = isFullscreen,
            onPrevChannel = {
              onPrevChannel()
              interactionCounter += 1
            },
            onNextChannel = {
              onNextChannel()
              interactionCounter += 1
            },
            onTogglePlayPause = {
              onTogglePlayPause()
              interactionCounter += 1
            },
            onCycleRatio = {
              onCycleRatio()
              interactionCounter += 1
            },
            onToggleFullscreen = {
              onFullscreenChanged(!isFullscreen)
              showControlsOverlay = false
            },
          )
        }
      }
    }
  }

  val bgBrush =
    Brush.verticalGradient(
      colors = listOf(accent.copy(alpha = 0.14f), theme.bg, Color(0xFF020203)),
    )

  BoxWithConstraints(
    modifier =
      Modifier
        .fillMaxSize()
        .background(bgBrush)
        .testTag("mobile_player_screen"),
  ) {
    val isLandscapeSplit = maxWidth > maxHeight && !isFullscreen

    if (isFullscreen) {
      Box(modifier = Modifier.fillMaxSize()) {
        sharedVideoViewport()
      }
    } else if (isLandscapeSplit) {
      Row(
        modifier =
          Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
      ) {
        Column(modifier = Modifier.weight(0.56f).fillMaxHeight().background(Color.Black)) {
          Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            sharedVideoViewport()
          }
          NowPlayingCompactBar(
            state = state,
            accent = accent,
            onRefreshCurrent = onRefreshCurrent,
            onToggleFavorite = { state.currentChannel?.let(onToggleFavorite) },
            onSwitchMode = onSwitchMode,
          )
        }
        Column(modifier = Modifier.weight(0.44f).fillMaxHeight()) {
          MobileTopHeader(
            channelCount = state.channels.size,
            accent = accent,
            onSearchClick = {
              selectedTab = MobileTab.HOME
              showSearchBar = !showSearchBar
            },
            onSwitchMode = onSwitchMode,
          )
          Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            MobileTabBody(
              selectedTab = selectedTab,
              state = state,
              showSearchBar = showSearchBar,
              showRecentsOnly = showRecentsOnly,
              onToggleRecentsOnly = { showRecentsOnly = !showRecentsOnly },
              onSearchQueryChange = onSearchQueryChange,
              onToggleGridView = onToggleGridView,
              onSelectCategory = { cat ->
                onSelectCategory(cat)
                selectedTab = MobileTab.HOME
              },
              onSelectChannel = onSelectChannel,
              onToggleFavorite = onToggleFavorite,
              onRefreshPlaylist = onRefreshPlaylist,
              onOpenCustomUrl = { showCustomUrlDialog = true },
              onPickM3uFile = onPickM3uFile,
              onResetDefaultPlaylist = onResetDefaultPlaylist,
              onLanguageChange = onLanguageChange,
              onToggleAutoPlay = onToggleAutoPlay,
              onSwitchMode = onSwitchMode,
              onSelectTheme = onSelectTheme,
              onRequestClearData = { showClearConfirm = true },
              onOpenTelegram = onOpenTelegram,
            )
          }
          MobileBottomNavBar(
            selectedTab = selectedTab,
            bn = bn,
            accent = accent,
            onSelectTab = { tab ->
              selectedTab = tab
              if (tab == MobileTab.FAVORITES) onSelectCategory("Favorites")
              else if (tab == MobileTab.HOME && state.activeCategory == "Favorites") onSelectCategory("All")
            },
          )
        }
      }
    } else {
      Column(
        modifier =
          Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
      ) {
        MobileTopHeader(
          channelCount = state.channels.size,
          accent = accent,
          onSearchClick = {
            selectedTab = MobileTab.HOME
            showSearchBar = !showSearchBar
          },
          onSwitchMode = onSwitchMode,
        )

        Box(
          modifier =
            Modifier
              .fillMaxWidth()
              .aspectRatio(16f / 9f)
              .background(Color.Black),
        ) {
          sharedVideoViewport()
        }

        NowPlayingCompactBar(
          state = state,
          accent = accent,
          onRefreshCurrent = onRefreshCurrent,
          onToggleFavorite = { state.currentChannel?.let(onToggleFavorite) },
          onSwitchMode = onSwitchMode,
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
          MobileTabBody(
            selectedTab = selectedTab,
            state = state,
            showSearchBar = showSearchBar,
            showRecentsOnly = showRecentsOnly,
            onToggleRecentsOnly = { showRecentsOnly = !showRecentsOnly },
            onSearchQueryChange = onSearchQueryChange,
            onToggleGridView = onToggleGridView,
            onSelectCategory = { cat ->
              onSelectCategory(cat)
              selectedTab = MobileTab.HOME
            },
            onSelectChannel = onSelectChannel,
            onToggleFavorite = onToggleFavorite,
            onRefreshPlaylist = onRefreshPlaylist,
            onOpenCustomUrl = { showCustomUrlDialog = true },
            onPickM3uFile = onPickM3uFile,
            onResetDefaultPlaylist = onResetDefaultPlaylist,
            onLanguageChange = onLanguageChange,
            onToggleAutoPlay = onToggleAutoPlay,
            onSwitchMode = onSwitchMode,
            onSelectTheme = onSelectTheme,
            onRequestClearData = { showClearConfirm = true },
            onOpenTelegram = onOpenTelegram,
          )
        }

        MobileBottomNavBar(
          selectedTab = selectedTab,
          bn = bn,
          accent = accent,
          onSelectTab = { tab ->
            selectedTab = tab
            if (tab == MobileTab.FAVORITES) onSelectCategory("Favorites")
            else if (tab == MobileTab.HOME && state.activeCategory == "Favorites") onSelectCategory("All")
          },
        )
      }
    }

    RrToastBanner(
      message = state.toastMessage,
      accent = accent,
      modifier =
        Modifier
          .align(Alignment.BottomCenter)
          .navigationBarsPadding()
          .padding(bottom = if (isFullscreen) 24.dp else 72.dp),
    )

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
  }
}

@Composable
private fun MobileTabBody(
  selectedTab: MobileTab,
  state: RrUiState,
  showSearchBar: Boolean,
  showRecentsOnly: Boolean,
  onToggleRecentsOnly: () -> Unit,
  onSearchQueryChange: (String) -> Unit,
  onToggleGridView: () -> Unit,
  onSelectCategory: (String) -> Unit,
  onSelectChannel: (ChannelItem) -> Unit,
  onToggleFavorite: (ChannelItem) -> Unit,
  onRefreshPlaylist: () -> Unit,
  onOpenCustomUrl: () -> Unit,
  onPickM3uFile: () -> Unit,
  onResetDefaultPlaylist: () -> Unit,
  onLanguageChange: (AppLanguage) -> Unit,
  onToggleAutoPlay: (Boolean) -> Unit,
  onSwitchMode: () -> Unit,
  onSelectTheme: (String) -> Unit,
  onRequestClearData: () -> Unit,
  onOpenTelegram: () -> Unit,
) {
  when (selectedTab) {
    MobileTab.HOME, MobileTab.FAVORITES ->
      MobileHomeTab(
        state = state,
        showSearchBar = showSearchBar,
        showRecentsOnly = showRecentsOnly,
        onToggleRecentsOnly = onToggleRecentsOnly,
        onSearchQueryChange = onSearchQueryChange,
        onToggleGridView = onToggleGridView,
        onSelectCategory = onSelectCategory,
        onSelectChannel = onSelectChannel,
        onToggleFavorite = onToggleFavorite,
        onRetryPlaylist = onRefreshPlaylist,
      )
    MobileTab.CATEGORIES ->
      MobileCategoriesTab(
        categories = state.categories,
        activeCategory = state.activeCategory,
        language = state.language,
        accent = state.activeTheme.accent,
        onSelectCategory = onSelectCategory,
      )
    MobileTab.SETTINGS ->
      MobileSettingsTab(
        state = state,
        onOpenCustomUrl = onOpenCustomUrl,
        onPickM3uFile = onPickM3uFile,
        onResetDefaultPlaylist = onResetDefaultPlaylist,
        onLanguageChange = onLanguageChange,
        onToggleAutoPlay = onToggleAutoPlay,
        onSwitchMode = onSwitchMode,
        onSelectTheme = onSelectTheme,
        onRequestClearData = onRequestClearData,
        onOpenTelegram = onOpenTelegram,
      )
  }
}

@Composable
private fun MobileTopHeader(
  channelCount: Int,
  accent: Color,
  onSearchClick: () -> Unit,
  onSwitchMode: () -> Unit,
) {
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Image(
        painter = painterResource(id = R.drawable.rr_logo),
        contentDescription = "RR LIVE TV",
        modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)),
      )
      Text(
        text = "RR LIVE TV",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
        color = Color.White,
      )
      if (channelCount > 0) {
        Surface(color = accent.copy(alpha = 0.2f), shape = CircleShape) {
          Text(
            text = "$channelCount",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
          )
        }
      }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
      IconButton(onClick = onSearchClick, modifier = Modifier.testTag("mobile_header_search")) {
        Icon(Icons.Rounded.Search, contentDescription = "Search", tint = Color.White)
      }
      IconButton(onClick = onSwitchMode, modifier = Modifier.testTag("mobile_header_switch_mode")) {
        Icon(
          painter = painterResource(id = R.drawable.ic_tv),
          contentDescription = "Switch Mode",
          tint = Color.White,
          modifier = Modifier.size(21.dp),
        )
      }
    }
  }
}

@Composable
private fun NowPlayingCompactBar(
  state: RrUiState,
  accent: Color,
  onRefreshCurrent: () -> Unit,
  onToggleFavorite: () -> Unit,
  onSwitchMode: () -> Unit,
) {
  val ch = state.currentChannel
  val isFav = ch != null && state.favoriteKeys.contains(ch.normKey)
  Surface(
    color = Color(0xFF0E080C),
    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.08f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      ChannelLogoBox(
        logoUrl = ch?.logo.orEmpty(),
        channelName = ch?.name ?: "TV",
        size = 36.dp,
        accent = accent,
        cornerRadius = 10.dp,
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = ch?.name ?: "RR LIVE TV",
          style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = ch?.group ?: state.playlistSourceLabel.ifBlank { "Live Stream" },
          style = MaterialTheme.typography.labelSmall,
          color = accent,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      IconButton(onClick = onRefreshCurrent, modifier = Modifier.testTag("mobile_now_refresh")) {
        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Channel", tint = Color.White)
      }
      IconButton(onClick = onToggleFavorite, modifier = Modifier.testTag("mobile_now_favorite")) {
        Icon(
          imageVector = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
          contentDescription = "Favorite Channel",
          tint = if (isFav) accent else Color.White,
        )
      }
    }
  }
}

@Composable
private fun MobilePlayerHudOverlay(
  state: RrUiState,
  isFullscreen: Boolean,
  onPrevChannel: () -> Unit,
  onNextChannel: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onCycleRatio: () -> Unit,
  onToggleFullscreen: () -> Unit,
) {
  val accent = state.activeTheme.accent
  Box(
    modifier =
      Modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = 0.42f))
        .padding(10.dp),
  ) {
    Row(
      modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Surface(
        shape = CircleShape,
        color = Color(0x99000000),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
      ) {
        Text(
          text = "LIVE • ${state.currentChannel?.name ?: "RR LIVE TV"}",
          style = MaterialTheme.typography.labelSmall,
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
      }
      Surface(
        shape = CircleShape,
        color = Color(0x99000000),
        modifier =
          Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(onClick = onCycleRatio)
            .testTag("mobile_ratio_button"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
          Icon(
            painter = painterResource(id = R.drawable.ic_aspect_ratio),
            contentDescription = "Aspect Ratio",
            tint = Color.White,
            modifier = Modifier.size(16.dp),
          )
          Text(state.aspectRatio.label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
      }
    }

    Row(
      modifier = Modifier.align(Alignment.Center),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
      IconButton(
        onClick = onPrevChannel,
        modifier =
          Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Color(0x88000000))
            .testTag("mobile_hud_prev"),
      ) {
        Icon(Icons.Rounded.KeyboardArrowLeft, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(28.dp))
      }

      IconButton(
        onClick = onTogglePlayPause,
        modifier =
          Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.88f))
            .testTag("mobile_hud_play_pause"),
      ) {
        if (state.playback.isPlaying && !state.playback.isUserPaused) {
          Icon(
            painter = painterResource(id = R.drawable.ic_pause),
            contentDescription = "Pause",
            tint = Color.White,
            modifier = Modifier.size(28.dp),
          )
        } else {
          Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(30.dp))
        }
      }

      IconButton(
        onClick = onNextChannel,
        modifier =
          Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Color(0x88000000))
            .testTag("mobile_hud_next"),
      ) {
        Icon(Icons.Rounded.KeyboardArrowRight, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(28.dp))
      }
    }

    IconButton(
      onClick = onToggleFullscreen,
      modifier =
        Modifier
          .align(Alignment.BottomEnd)
          .size(48.dp)
          .clip(CircleShape)
          .background(Color(0x99000000))
          .testTag("mobile_fullscreen_toggle"),
    ) {
      Icon(
        painter = painterResource(id = if (isFullscreen) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen),
        contentDescription = if (isFullscreen) "Exit Fullscreen" else "Fullscreen",
        tint = Color.White,
        modifier = Modifier.size(22.dp),
      )
    }
  }
}

@Composable
private fun MobileBottomNavBar(
  selectedTab: MobileTab,
  bn: Boolean,
  accent: Color,
  onSelectTab: (MobileTab) -> Unit,
) {
  Surface(
    color = Color(0xF00B0609),
    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.09f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
      horizontalArrangement = Arrangement.SpaceEvenly,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      NavTabButton(
        label = if (bn) "হোম" else "Home",
        selected = selectedTab == MobileTab.HOME,
        accent = accent,
        onClick = { onSelectTab(MobileTab.HOME) },
        testTag = "mobile_tab_home",
      ) { Icon(Icons.Rounded.Home, contentDescription = null, tint = it, modifier = Modifier.size(22.dp)) }

      NavTabButton(
        label = if (bn) "ক্যাটাগরি" else "Categories",
        selected = selectedTab == MobileTab.CATEGORIES,
        accent = accent,
        onClick = { onSelectTab(MobileTab.CATEGORIES) },
        testTag = "mobile_tab_categories",
      ) { Icon(painter = painterResource(R.drawable.ic_category), contentDescription = null, tint = it, modifier = Modifier.size(21.dp)) }

      NavTabButton(
        label = if (bn) "পছন্দ" else "Favorites",
        selected = selectedTab == MobileTab.FAVORITES,
        accent = accent,
        onClick = { onSelectTab(MobileTab.FAVORITES) },
        testTag = "mobile_tab_favorites",
      ) { Icon(Icons.Rounded.Favorite, contentDescription = null, tint = it, modifier = Modifier.size(21.dp)) }

      NavTabButton(
        label = if (bn) "সেটিংস" else "Settings",
        selected = selectedTab == MobileTab.SETTINGS,
        accent = accent,
        onClick = { onSelectTab(MobileTab.SETTINGS) },
        testTag = "mobile_tab_settings",
      ) { Icon(Icons.Rounded.Settings, contentDescription = null, tint = it, modifier = Modifier.size(21.dp)) }
    }
  }
}

@Composable
private fun NavTabButton(
  label: String,
  selected: Boolean,
  accent: Color,
  onClick: () -> Unit,
  testTag: String,
  icon: @Composable (Color) -> Unit,
) {
  val tint = if (selected) accent else RrTextMuted
  Column(
    modifier =
      Modifier
        .minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(12.dp))
        .clickable(onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 6.dp)
        .testTag(testTag),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    icon(tint)
    Text(
      text = label,
      fontSize = 11.sp,
      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
      color = tint,
      maxLines = 1,
    )
  }
}
