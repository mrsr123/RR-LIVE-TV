package com.example

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppLanguage
import com.example.data.AppMode
import com.example.ui.RrViewModel
import com.example.ui.components.MaintenanceOverlay
import com.example.ui.components.ModeSelectorScreen
import com.example.ui.components.ModeSwitchDialog
import com.example.ui.components.NoticeOverlay
import com.example.ui.components.PopupAdOverlay
import com.example.ui.mobile.MobilePlayerScreen
import com.example.ui.theme.RrLiveTvTheme
import com.example.ui.theme.RrObsidian
import com.example.ui.tv.TvPlayerScreen

class MainActivity : ComponentActivity() {

  private val viewModel: RrViewModel by viewModels()

  private var isMobileFullscreen by mutableStateOf(false)
  private var lastBackPressedMs = 0L

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      val lp = window.attributes
      lp.layoutInDisplayCutoutMode =
        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
      window.attributes = lp
    }
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

    setContent {
      val uiState by viewModel.uiState.collectAsStateWithLifecycle()

      val m3uFilePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
          if (uri != null) {
            viewModel.applyCustomFileUri(uri)
          }
        }

      LaunchedEffect(uiState.selectedMode, uiState.showModeSelector, isMobileFullscreen) {
        val targetOrientation =
          when {
            uiState.showModeSelector || uiState.selectedMode == null ->
              ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            uiState.selectedMode == AppMode.TV ->
              ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            isMobileFullscreen ->
              ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ->
              ActivityInfo.SCREEN_ORIENTATION_SENSOR
          }
        if (requestedOrientation != targetOrientation) {
          requestedOrientation = targetOrientation
        }

        val immersive =
          !uiState.showModeSelector &&
            (uiState.selectedMode == AppMode.TV || isMobileFullscreen)
        applySystemBarsVisibility(immersive)
      }

      RrLiveTvTheme {
        Box(modifier = Modifier.fillMaxSize().background(RrObsidian)) {
          val currentMode = uiState.selectedMode
          if (uiState.showModeSelector || currentMode == null) {
            ModeSelectorScreen(
              onSelectMode = { mode ->
                isMobileFullscreen = false
                viewModel.selectMode(mode)
              },
            )
          } else {
            when (currentMode) {
              AppMode.MOBILE ->
                MobilePlayerScreen(
                  state = uiState,
                  playerController = viewModel.playerController,
                  isFullscreen = isMobileFullscreen,
                  onFullscreenChanged = { fs -> isMobileFullscreen = fs },
                  onSelectChannel = { ch -> viewModel.playChannel(ch) },
                  onNextChannel = { viewModel.nextChannel() },
                  onPrevChannel = { viewModel.prevChannel() },
                  onTogglePlayPause = { viewModel.togglePlayPause() },
                  onRefreshCurrent = { viewModel.refreshCurrentChannel() },
                  onCycleRatio = { viewModel.cycleAspectRatio() },
                  onToggleFavorite = { ch -> viewModel.toggleFavorite(ch) },
                  onSelectCategory = { cat -> viewModel.setCategory(cat) },
                  onSearchQueryChange = { q -> viewModel.setSearchQuery(q) },
                  onToggleGridView = { viewModel.setGridView(!uiState.isGridView) },
                  onRefreshPlaylist = { viewModel.refreshPlaylistNow() },
                  onOpenCustomUrl = { url -> viewModel.applyCustomUrl(url) },
                  onPickM3uFile = {
                    m3uFilePicker.launch(
                      arrayOf(
                        "audio/x-mpegurl",
                        "application/vnd.apple.mpegurl",
                        "application/x-mpegurl",
                        "text/plain",
                        "*/*",
                      ),
                    )
                  },
                  onResetDefaultPlaylist = { viewModel.resetDefaultPlaylist() },
                  onLanguageChange = { lang -> viewModel.setLanguage(lang) },
                  onToggleAutoPlay = { enabled -> viewModel.setAutoPlay(enabled) },
                  onSwitchMode = { viewModel.openModeSwitcher() },
                  onSelectTheme = { id -> viewModel.setTheme(id) },
                  onClearAllData = { viewModel.clearAllUserData() },
                  onOpenTelegram = { openExternalUrl(TELEGRAM_URL) },
                  onRootBackPressed = { handleDoubleBackExit() },
                )

              AppMode.TV ->
                TvPlayerScreen(
                  state = uiState,
                  playerController = viewModel.playerController,
                  onSelectChannel = { ch -> viewModel.playChannel(ch) },
                  onNextChannel = { viewModel.nextChannel(showFeedback = false) },
                  onPrevChannel = { viewModel.prevChannel(showFeedback = false) },
                  onRefreshCurrent = { viewModel.refreshCurrentChannel() },
                  onCycleRatio = { viewModel.cycleAspectRatio() },
                  onToggleFavorite = { ch -> viewModel.toggleFavorite(ch) },
                  onSelectCategory = { cat -> viewModel.setCategory(cat) },
                  onSearchQueryChange = { q -> viewModel.setSearchQuery(q) },
                  onRefreshPlaylist = { viewModel.refreshPlaylistNow() },
                  onOpenCustomUrl = { url -> viewModel.applyCustomUrl(url) },
                  onPickM3uFile = {
                    m3uFilePicker.launch(
                      arrayOf(
                        "audio/x-mpegurl",
                        "application/vnd.apple.mpegurl",
                        "application/x-mpegurl",
                        "text/plain",
                        "*/*",
                      ),
                    )
                  },
                  onResetDefaultPlaylist = { viewModel.resetDefaultPlaylist() },
                  onToggleLanguage = {
                    val next =
                      if (uiState.language == AppLanguage.BN) AppLanguage.EN else AppLanguage.BN
                    viewModel.setLanguage(next)
                  },
                  onSwitchMode = { viewModel.openModeSwitcher() },
                  onClearAllData = { viewModel.clearAllUserData() },
                  onOpenTelegram = { openExternalUrl(TELEGRAM_URL) },
                  onRootBackPressed = { handleDoubleBackExit() },
                )
            }
          }

          if (uiState.showModeSwitcherDialog) {
            ModeSwitchDialog(
              currentMode = uiState.selectedMode,
              onSelectMode = { mode ->
                isMobileFullscreen = false
                viewModel.selectMode(mode)
              },
              onDismiss = { viewModel.dismissModeSwitcher() },
            )
          }

          uiState.activeNotice?.let { notice ->
            if (!uiState.isMaintenanceActive) {
              NoticeOverlay(
                notice = notice,
                remainingSec = uiState.noticeRemainingSec,
                onOpenLink = { url -> openExternalUrl(url) },
                onDismiss = { viewModel.dismissNotice() },
              )
            }
          }

          uiState.activeAd?.let { ad ->
            if (!uiState.isMaintenanceActive && uiState.activeNotice == null) {
              PopupAdOverlay(
                ad = ad,
                remainingSec = uiState.adRemainingSec,
                onOpenLink = { url -> openExternalUrl(url) },
                onDismiss = { viewModel.dismissAd() },
              )
            }
          }

          if (uiState.isMaintenanceActive && !uiState.showModeSelector) {
            MaintenanceOverlay(
              message = uiState.remoteConfig.maintenance.message,
              onExitApp = { finish() },
            )
          }
        }
      }
    }
  }

  override fun onStart() {
    super.onStart()
    viewModel.onAppForegrounded()
  }

  override fun onResume() {
    super.onResume()
    val state = viewModel.uiState.value
    val immersive =
      !state.showModeSelector && (state.selectedMode == AppMode.TV || isMobileFullscreen)
    applySystemBarsVisibility(immersive)
  }

  override fun onStop() {
    viewModel.onAppBackgrounded()
    super.onStop()
  }

  private fun handleDoubleBackExit() {
    val now = SystemClock.elapsedRealtime()
    if (now - lastBackPressedMs < 2000L) {
      finish()
    } else {
      lastBackPressedMs = now
      Toast.makeText(this, getString(R.string.exit_press_again), Toast.LENGTH_SHORT).show()
    }
  }

  private fun applySystemBarsVisibility(immersive: Boolean) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    val controller = WindowInsetsControllerCompat(window, window.decorView)
    if (immersive) {
      controller.systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      controller.hide(WindowInsetsCompat.Type.systemBars())
    } else {
      controller.show(WindowInsetsCompat.Type.systemBars())
      controller.isAppearanceLightStatusBars = false
      controller.isAppearanceLightNavigationBars = false
    }
  }

  private fun openExternalUrl(rawUrl: String) {
    val normalized =
      rawUrl.trim().let {
        if (it.startsWith("http://", ignoreCase = true) ||
          it.startsWith("https://", ignoreCase = true) ||
          it.startsWith("tg:", ignoreCase = true)
        ) {
          it
        } else {
          "https://$it"
        }
      }
    try {
      startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
    } catch (_: Exception) {}
  }

  companion object {
    private const val TELEGRAM_URL = "https://t.me/rrlivetv"
  }
}
