package com.example

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppMode
import com.example.ui.RrViewModel
import com.example.ui.components.MaintenanceOverlay
import com.example.ui.components.ModeSelectorScreen
import com.example.ui.components.ModeSwitchDialog
import com.example.ui.components.NoticeOverlay
import com.example.ui.components.PopupAdOverlay
import com.example.ui.components.RrWebViewContainer
import com.example.ui.components.SplashScreenOverlay
import com.example.ui.theme.RrLiveTvTheme
import com.example.ui.theme.RrObsidian
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

  private val viewModel: RrViewModel by viewModels()

  private var activeWebView: WebView? = null
  private var isHtmlFullscreen by mutableStateOf(false)
  private var isHtmlTextInputActive = false
  private var lastBackPressedMs = 0L
  private var lastImmersiveApplied: Boolean? = null
  private var activityCreateMs = 0L

  override fun onCreate(savedInstanceState: Bundle?) {
    activityCreateMs = SystemClock.elapsedRealtime()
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
    val initialState = viewModel.uiState.value
    val isTvCold =
      (getSystemService(UI_MODE_SERVICE) as? android.app.UiModeManager)?.currentModeType ==
        android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
    val initialImmersive =
      if (initialState.showModeSelector) isTvCold else (initialState.selectedMode == AppMode.TV)
    applySystemBarsVisibility(initialImmersive)

    onBackPressedDispatcher.addCallback(
      this,
      object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
          val state = viewModel.uiState.value
          if (state.showModeSwitcherDialog) {
            viewModel.dismissModeSwitcher()
            return
          }
          if (state.isMaintenanceActive && !state.showModeSelector) {
            handleDoubleBackExit()
            return
          }
          if (state.activeNotice != null) {
            viewModel.dismissNotice()
            return
          }
          if (state.activeAd != null) {
            viewModel.dismissAd()
            return
          }
          val wv = activeWebView
          if (wv != null && state.selectedMode != null && !state.showModeSelector) {
            runCatching {
              wv.evaluateJavascript("window.__rrHandleBack ? window.__rrHandleBack() : false") { result ->
                if (result == "true") {
                  return@evaluateJavascript
                }
                handleDoubleBackExit()
              }
            }.onFailure { handleDoubleBackExit() }
          } else {
            handleDoubleBackExit()
          }
        }
      },
    )

    setContent {
      val uiState by viewModel.uiState.collectAsStateWithLifecycle()
      var initialContentReady by remember { mutableStateOf(false) }
      // Paint SplashScreenOverlay on frame 1 before instantiating heavy WebView/ExoPlayer/OkHttp.
      var mountContent by remember { mutableStateOf(!uiState.showSplash) }
      var isSwitchingMode by remember { mutableStateOf(false) }

      LaunchedEffect(isSwitchingMode) {
        if (isSwitchingMode) {
          // Give Android hardware video decoders time to release old WebView <video> before mounting TV ExoPlayer.
          delay(220L)
          isSwitchingMode = false
        }
      }

      LaunchedEffect(Unit) {
        if (!mountContent) {
          withFrameNanos {}
          // Only replace the native splash window background after Compose frame 1 is on screen.
          window.setBackgroundDrawable(ColorDrawable(AndroidColor.rgb(5, 4, 6)))
          mountContent = true
        } else {
          withFrameNanos {}
          window.setBackgroundDrawable(ColorDrawable(AndroidColor.rgb(5, 4, 6)))
        }
      }

      LaunchedEffect(uiState.showSplash) {
        if (!uiState.showSplash) return@LaunchedEffect
        val splashShownMs = SystemClock.elapsedRealtime()
        val elapsedSinceTap = splashShownMs - activityCreateMs
        val targetTotalMs = 1500L
        val remainingToTarget = (targetTotalMs - elapsedSinceTap).coerceAtLeast(0L)
        val waitMs = maxOf(remainingToTarget, 450L)
        delay(waitMs)
        while (!initialContentReady && SystemClock.elapsedRealtime() - splashShownMs < 1600L) {
          delay(50L)
        }
        viewModel.dismissSplash()
      }

      LaunchedEffect(uiState.selectedMode, uiState.showModeSelector, isHtmlFullscreen) {
        val isTvDevice =
          (getSystemService(UI_MODE_SERVICE) as? android.app.UiModeManager)?.currentModeType ==
            android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
        val targetOrientation =
          when {
            uiState.showModeSelector || uiState.selectedMode == null ->
              ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            uiState.selectedMode == AppMode.TV ->
              ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            isHtmlFullscreen ->
              ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ->
              ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
          }
        val immersive =
          if (uiState.showModeSelector) {
            isTvDevice
          } else {
            uiState.selectedMode == AppMode.TV || isHtmlFullscreen
          }
        if (immersive) {
          applySystemBarsVisibility(true)
          if (requestedOrientation != targetOrientation) {
            requestedOrientation = targetOrientation
          }
        } else {
          if (requestedOrientation != targetOrientation) {
            requestedOrientation = targetOrientation
          }
          applySystemBarsVisibility(false)
        }
      }

      RrLiveTvTheme {
        Box(modifier = Modifier.fillMaxSize().background(RrObsidian)) {
          val currentMode = uiState.selectedMode
          if (uiState.showModeSelector || currentMode == null) {
            ModeSelectorScreen(
              onSelectMode = { mode ->
                isHtmlFullscreen = false
                isHtmlTextInputActive = false
                mountContent = true
                viewModel.selectMode(mode)
              },
            )
          } else if (mountContent && !isSwitchingMode) {
            RrWebViewContainer(
              mode = currentMode,
              rawConfigJson = uiState.rawConfigJson,
              isConfigCacheReady = uiState.isConfigCacheReady,
              isPausedByOverlay = uiState.shouldPausePlayback,
              isFullscreen = isHtmlFullscreen,
              onSwitchMode = { viewModel.openModeSwitcher() },
              onOpenExternalUrl = { url -> openExternalUrl(url) },
              onFullscreenChanged = { fs -> isHtmlFullscreen = fs },
              onInputActiveChanged = { active -> isHtmlTextInputActive = active },
              onExitRequested = { finish() },
              onWebViewReady = { wv -> activeWebView = wv },
              onWebViewDisposed = { disposed ->
                if (activeWebView === disposed) {
                  activeWebView = null
                }
              },
              onInitialReady = { initialContentReady = true },
            )
          }

          if (uiState.showModeSwitcherDialog) {
            ModeSwitchDialog(
              currentMode = uiState.selectedMode,
              onSelectMode = { mode ->
                val changed = mode != uiState.selectedMode
                isHtmlFullscreen = false
                isHtmlTextInputActive = false
                if (changed) {
                  activeWebView?.let { wv ->
                    runCatching {
                      wv.evaluateJavascript(
                        "window.__rrSetOverlayPaused && window.__rrSetOverlayPaused(true);",
                        null,
                      )
                    }
                  }
                  isSwitchingMode = true
                }
                viewModel.selectMode(mode)
              },
              onDismiss = { viewModel.dismissModeSwitcher() },
            )
          }

          if (!uiState.showSplash) {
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

          AnimatedVisibility(
            visible = uiState.showSplash && !uiState.showModeSelector,
            exit = fadeOut(animationSpec = tween(durationMillis = 220)),
          ) {
            SplashScreenOverlay(isTvMode = currentMode == AppMode.TV)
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
    activeWebView?.onResume()
    activeWebView?.resumeTimers()
    val state = viewModel.uiState.value
    val isTvDevice =
      (getSystemService(UI_MODE_SERVICE) as? android.app.UiModeManager)?.currentModeType ==
        android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
    val immersive =
      if (state.showModeSelector) isTvDevice else (state.selectedMode == AppMode.TV || isHtmlFullscreen)
    applySystemBarsVisibility(immersive)
  }

  override fun onPause() {
    activeWebView?.onPause()
    super.onPause()
  }

  override fun onStop() {
    viewModel.onAppBackgrounded()
    super.onStop()
  }

  override fun dispatchKeyEvent(event: KeyEvent): Boolean {
    val state = viewModel.uiState.value
    val hasComposeModal =
      state.showSplash ||
        state.showModeSelector ||
        state.showModeSwitcherDialog ||
        state.isMaintenanceActive ||
        state.activeNotice != null ||
        state.activeAd != null

    if (
      !hasComposeModal &&
        state.selectedMode == AppMode.TV &&
        !isHtmlTextInputActive &&
        activeWebView != null
    ) {
      if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
        if (event.action == KeyEvent.ACTION_DOWN) return true
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
          onBackPressedDispatcher.onBackPressed()
          return true
        }
      }
      if (isTvRemoteKey(event.keyCode)) {
        val isNoRepeatKey =
          isTvDigitKey(event.keyCode) ||
            event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            event.keyCode == KeyEvent.KEYCODE_ENTER ||
            event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
            event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
        if (event.action == KeyEvent.ACTION_DOWN && isNoRepeatKey && event.repeatCount > 0) {
          return true
        }
        val needsUp =
          event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            event.keyCode == KeyEvent.KEYCODE_ENTER ||
            event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
            event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
        val type =
          when (event.action) {
            KeyEvent.ACTION_DOWN -> "down"
            KeyEvent.ACTION_UP -> if (needsUp) "up" else return true
            else -> null
          }
        if (type != null) {
          runCatching {
            activeWebView?.evaluateJavascript(
              "window.__rrOnTvKey && window.__rrOnTvKey('$type',${event.keyCode});",
              null,
            )
          }
          return true
        }
      }
    }
    return super.dispatchKeyEvent(event)
  }

  private fun isTvDigitKey(keyCode: Int): Boolean =
    keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 ||
      keyCode in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9

  private fun isTvRemoteKey(keyCode: Int): Boolean =
    when (keyCode) {
      KeyEvent.KEYCODE_DPAD_UP,
      KeyEvent.KEYCODE_DPAD_DOWN,
      KeyEvent.KEYCODE_DPAD_LEFT,
      KeyEvent.KEYCODE_DPAD_RIGHT,
      KeyEvent.KEYCODE_DPAD_CENTER,
      KeyEvent.KEYCODE_ENTER,
      KeyEvent.KEYCODE_NUMPAD_ENTER,
      KeyEvent.KEYCODE_MENU,
      KeyEvent.KEYCODE_CHANNEL_UP,
      KeyEvent.KEYCODE_CHANNEL_DOWN,
      KeyEvent.KEYCODE_INFO,
      KeyEvent.KEYCODE_PROG_RED,
      KeyEvent.KEYCODE_DEL,
      -> true
      else -> isTvDigitKey(keyCode)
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
    if (lastImmersiveApplied == immersive) return
    lastImmersiveApplied = immersive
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
}
