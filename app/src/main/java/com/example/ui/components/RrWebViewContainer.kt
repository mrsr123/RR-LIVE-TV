package com.example.ui.components

import android.content.Context
import android.content.res.Configuration
import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.AppMode
import com.example.data.AssetVault
import com.example.data.PlaylistDiskCache
import com.example.data.RemoteConfigParser
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

private object CacheHygiene {
  private const val MAX_CACHE_BYTES = 4L * 1024L * 1024L
  private const val TARGET_CACHE_BYTES = 1L * 1024L * 1024L

  fun pruneIfOversized(context: Context) {
    val appCtx = context.applicationContext
    // Never delete live Chromium app_webview files while WebView is running (prevents SIGSEGV/crashes).
    val dirs = buildList {
      add(appCtx.cacheDir)
      appCtx.externalCacheDir?.let { add(it) }
    }
    val files = mutableListOf<File>()
    var totalSize = 0L
    for (dir in dirs) {
      if (!dir.exists() || !dir.isDirectory) continue
      dir.walkTopDown().forEach { f ->
        if (f.isFile) {
          files.add(f)
          totalSize += f.length()
        }
      }
    }
    if (totalSize <= MAX_CACHE_BYTES) return
    files.sortBy { it.lastModified() }
    for (f in files) {
      if (totalSize <= TARGET_CACHE_BYTES) break
      val len = f.length()
      if (f.delete()) {
        totalSize -= len
      }
    }
  }

  fun clearAllCache(context: Context) {
    val appCtx = context.applicationContext
    runCatching { appCtx.cacheDir.deleteRecursively() }
    runCatching { appCtx.codeCacheDir.deleteRecursively() }
    runCatching { appCtx.externalCacheDir?.deleteRecursively() }
    val webViewDir = File(appCtx.applicationInfo.dataDir, "app_webview")
    listOf(
      "Default/Cache",
      "Default/Code Cache",
      "Default/GPUCache",
      "Default/Media Cache",
      "Default/Service Worker",
      "Default/IndexedDB",
      "Cache",
    ).forEach { rel -> runCatching { File(webViewDir, rel).deleteRecursively() } }
  }
}

private object NativeWebFetcher {
  private val client =
    OkHttpClient.Builder()
      .connectTimeout(8, TimeUnit.SECONDS)
      .readTimeout(12, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .build()

  fun fetchText(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("http://", ignoreCase = true) &&
      !trimmed.startsWith("https://", ignoreCase = true)
    ) {
      return null
    }
    val normalized =
      Regex("""^https?://github\.com/([^/]+)/([^/]+)/(?:blob|raw)/(.+)$""", RegexOption.IGNORE_CASE)
        .matchEntire(trimmed)
        ?.let { m -> "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}/${m.groupValues[3]}" }
        ?: trimmed
    val req =
      Request.Builder()
        .url(normalized)
        .header("User-Agent", "RR-LIVE-TV/1.0.5")
        .header("Cache-Control", "no-cache")
        .get()
        .build()
    return try {
      client.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return null
        val body = resp.body ?: return null
        val len = body.contentLength()
        if (len > 8L * 1024L * 1024L) return null
        val stream = body.byteStream()
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
          val n = stream.read(buf)
          if (n <= 0) break
          total += n
          if (total > 8 * 1024 * 1024) return null
          out.write(buf, 0, n)
        }
        out.toString(Charsets.UTF_8.name())
      }
    } catch (_: Throwable) {
      null
    }
  }
}

private class RrAndroidBridge(
  private val getRemoteJson: () -> String,
  private val onSwitchMode: () -> Unit,
  private val onOpenExternalUrl: (String) -> Unit,
  private val onFullscreenChanged: (Boolean) -> Unit,
  private val onInputActiveChanged: (Boolean) -> Unit,
  private val onExitRequested: () -> Unit,
  private val onFetchTextResult: (String, String?) -> Unit,
  private val onClearCacheRequested: () -> Unit,
  private val onReloadRequested: () -> Unit,
  private val getCachedPlaylistText: () -> String,
  private val onSaveCachedPlaylist: (String) -> Unit,
  private val onReadyNotified: () -> Unit,
  private val onPreloadLogos: (String) -> Unit,
  private val onSyncPlaylistLogos: (String, String) -> Unit,
  private val onFocusInlineInput: (Float, Float) -> Unit,
  private val onOpenTvInput: (String, String) -> Unit,
  private val onCloseTvInput: () -> Unit,
) {
  @JavascriptInterface
  fun getRemoteConfigJson(): String = getRemoteJson()

  @JavascriptInterface
  fun switchMode() {
    onSwitchMode()
  }

  @JavascriptInterface
  fun openExternalUrl(url: String) {
    onOpenExternalUrl(url)
  }

  @JavascriptInterface
  fun setFullscreen(fullscreen: Boolean) {
    onFullscreenChanged(fullscreen)
  }

  @JavascriptInterface
  fun setInputActive(active: Boolean) {
    onInputActiveChanged(active)
  }

  @JavascriptInterface
  fun exit() {
    onExitRequested()
  }

  @JavascriptInterface
  fun clearCacheData() {
    onClearCacheRequested()
  }

  @JavascriptInterface
  fun reloadApp() {
    onReloadRequested()
  }

  @JavascriptInterface
  fun getCachedPlaylist(): String = getCachedPlaylistText()

  @JavascriptInterface
  fun saveCachedPlaylist(text: String) {
    onSaveCachedPlaylist(text)
  }

  @JavascriptInterface
  fun notifyReady() {
    onReadyNotified()
  }

  @JavascriptInterface
  fun preloadLogos(urlsJson: String) {
    onPreloadLogos(urlsJson)
  }

  @JavascriptInterface
  fun syncPlaylistLogos(playlistSig: String, urlsJson: String) {
    onSyncPlaylistLogos(playlistSig, urlsJson)
  }

  @JavascriptInterface
  fun focusInlineInput(normX: Float, normY: Float) {
    onFocusInlineInput(normX, normY)
  }

  @JavascriptInterface
  fun openTvInput(kind: String, currentValue: String) {
    onOpenTvInput(kind, currentValue)
  }

  @JavascriptInterface
  fun closeTvInput() {
    onCloseTvInput()
  }

  @JavascriptInterface
  fun fetchTextAsync(reqId: String, url: String) {
    thread(isDaemon = true, name = "rr-web-fetch") {
      val body = NativeWebFetcher.fetchText(url)
      onFetchTextResult(reqId, body)
    }
  }
}

private class TvMediaBridge(
  private val onPlayStream: (String, Int) -> Unit,
  private val onStopStream: () -> Unit,
  private val onSetAspectMode: (String) -> Unit,
  private val onPreloadLogos: (String) -> Unit,
  private val onSyncPlaylistLogos: (String, String) -> Unit,
) {
  @JavascriptInterface
  fun playStream(url: String, token: Int) {
    onPlayStream(url, token)
  }

  @JavascriptInterface
  fun stopStream() {
    onStopStream()
  }

  @JavascriptInterface
  fun setAspectMode(modeName: String) {
    onSetAspectMode(modeName)
  }

  @JavascriptInterface
  fun preloadLogos(urlsJson: String) {
    onPreloadLogos(urlsJson)
  }

  @JavascriptInterface
  fun syncPlaylistLogos(playlistSig: String, urlsJson: String) {
    onSyncPlaylistLogos(playlistSig, urlsJson)
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RrWebViewContainer(
  mode: AppMode,
  rawConfigJson: String,
  isConfigCacheReady: Boolean = true,
  isPausedByOverlay: Boolean,
  isFullscreen: Boolean,
  onSwitchMode: () -> Unit,
  onOpenExternalUrl: (String) -> Unit,
  onFullscreenChanged: (Boolean) -> Unit,
  onInputActiveChanged: (Boolean) -> Unit,
  onExitRequested: () -> Unit,
  onWebViewReady: (WebView) -> Unit,
  onWebViewDisposed: (WebView) -> Unit,
  onInitialReady: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val density = LocalDensity.current
  val hostView = LocalView.current
  val isPortraitViewport =
    LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
  val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)

  val rawTopDp = with(density) { safeInsets.getTop(this).toDp().value.roundToInt() }
  val rawBottomDp = with(density) { safeInsets.getBottom(this).toDp().value.roundToInt() }
  val rawLeftDp =
    with(density) { safeInsets.getLeft(this, LayoutDirection.Ltr).toDp().value.roundToInt() }
  val rawRightDp =
    with(density) { safeInsets.getRight(this, LayoutDirection.Ltr).toDp().value.roundToInt() }

  var cachedPortraitTopDp by remember(mode) { mutableStateOf<Int?>(null) }
  var cachedPortraitBottomDp by remember(mode) { mutableStateOf<Int?>(null) }

  if (mode == AppMode.MOBILE && !isFullscreen && isPortraitViewport) {
    if (rawTopDp > 0) cachedPortraitTopDp = rawTopDp
    if (rawBottomDp > 0) cachedPortraitBottomDp = rawBottomDp
  }

  val targetTopDp =
    if (mode == AppMode.MOBILE && !isFullscreen) {
      if (rawTopDp > 0) rawTopDp else (cachedPortraitTopDp ?: 0)
    } else 0
  val targetBottomDp =
    if (mode == AppMode.MOBILE && !isFullscreen) {
      if (rawBottomDp > 0) rawBottomDp else (cachedPortraitBottomDp ?: 0)
    } else 0
  val targetLeftDp = if (mode == AppMode.MOBILE && !isFullscreen) rawLeftDp else 0
  val targetRightDp = if (mode == AppMode.MOBILE && !isFullscreen) rawRightDp else 0

  val latestInsetsTuple by rememberUpdatedState(listOf(targetTopDp, targetBottomDp, targetLeftDp, targetRightDp))

  val latestJson by rememberUpdatedState(rawConfigJson)
  val latestConfigCacheReady by rememberUpdatedState(isConfigCacheReady)
  val latestSwitchMode by rememberUpdatedState(onSwitchMode)
  val latestOpenExternal by rememberUpdatedState(onOpenExternalUrl)
  val latestFullscreen by rememberUpdatedState(onFullscreenChanged)
  val latestInputActive by rememberUpdatedState(onInputActiveChanged)
  val latestExit by rememberUpdatedState(onExitRequested)
  val latestInitialReady by rememberUpdatedState(onInitialReady)

  var pageLoaded by remember(mode) { mutableStateOf(false) }
  var renderGeneration by remember(mode) { mutableStateOf(0) }
  var lastAppliedInsets by remember(mode) { mutableStateOf<List<Int>?>(null) }
  var tvAspectMode by remember(mode) { mutableStateOf("Fit") }
  var isLifecyclePaused by remember(mode) { mutableStateOf(false) }
  val activeTvWebView = remember(mode) { arrayOfNulls<WebView>(1) }
  val disposedFlag = remember(mode, renderGeneration) { java.util.concurrent.atomic.AtomicBoolean(false) }
  val inputActiveRef = remember(mode, renderGeneration) { java.util.concurrent.atomic.AtomicBoolean(false) }

  // Enable native RAM/disk WebP logo caching for BOTH TV and Mobile (instant logos + lower WebView RAM).
  val logoCache = remember(mode) { TvLogoCache(context) }

  val tvInputProxy =
    remember(mode) {
      if (mode == AppMode.TV) {
        TvInlineInputProxy(
          context = context,
          onLiveText = { kind, text, submit, closed ->
            val wv = activeTvWebView[0] ?: return@TvInlineInputProxy
            val kJs = JSONObject.quote(kind)
            val tJs = JSONObject.quote(text)
            wv.post {
              if (!disposedFlag.get()) {
                runCatching {
                  wv.evaluateJavascript(
                    "window.__rrSyncInlineInput && window.__rrSyncInlineInput($kJs, $tJs, $submit, $closed);",
                    null,
                  )
                }
              }
            }
          },
          onActiveChanged = { active ->
            inputActiveRef.set(active)
            latestInputActive(active)
          },
          onReturnFocusToWebView = {
            val wv = activeTvWebView[0]
            wv?.post {
              if (!disposedFlag.get()) {
                wv.requestFocus()
              }
            }
          },
        )
      } else {
        null
      }
    }

  val tvPlayer =
    remember(mode) {
      if (mode == AppMode.TV) {
        TvNativePlayer(context) { token, state ->
          val wv = activeTvWebView[0] ?: return@TvNativePlayer
          val safeState = JSONObject.quote(state)
          wv.post {
            if (!disposedFlag.get()) {
              runCatching {
                wv.evaluateJavascript(
                  "window.__rrNativeState && window.__rrNativeState($token, $safeState);",
                  null,
                )
              }
            }
          }
        }
      } else {
        null
      }
    }

  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner, tvPlayer) {
    if (tvPlayer == null) {
      onDispose {}
    } else {
      val observer = LifecycleEventObserver { _, event ->
        when (event) {
          Lifecycle.Event.ON_PAUSE -> isLifecyclePaused = true
          Lifecycle.Event.ON_RESUME -> isLifecyclePaused = false
          else -> Unit
        }
      }
      lifecycleOwner.lifecycle.addObserver(observer)
      onDispose {
        lifecycleOwner.lifecycle.removeObserver(observer)
      }
    }
  }

  DisposableEffect(tvPlayer, logoCache, tvInputProxy) {
    onDispose {
      tvInputProxy?.release()
      tvPlayer?.release()
      logoCache.release()
    }
  }

  LaunchedEffect(tvPlayer, isPausedByOverlay, isLifecyclePaused) {
    tvPlayer?.setPaused(isPausedByOverlay || isLifecyclePaused)
  }

  LaunchedEffect(mode) {
    delay(15_000L)
    while (isActive) {
      withContext(Dispatchers.IO) {
        CacheHygiene.pruneIfOversized(context)
      }
      delay(120_000L)
    }
  }
  var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
  var customView by remember { mutableStateOf<View?>(null) }
  var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

  val filePickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      val cb = pendingFileCallback
      pendingFileCallback = null
      if (cb != null) {
        cb.onReceiveValue(if (uri != null) arrayOf(uri) else emptyArray())
      }
    }

  fun resolveInitialInsets(): List<Int> {
    if (mode != AppMode.MOBILE || isFullscreen) return listOf(0, 0, 0, 0)
    var top = targetTopDp
    var bottom = targetBottomDp
    var left = targetLeftDp
    var right = targetRightDp
    if (top <= 0 || (isPortraitViewport && bottom <= 0)) {
      val rootInsets = ViewCompat.getRootWindowInsets(hostView)
      if (rootInsets != null) {
        val sys =
          rootInsets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
          )
        val dens = context.resources.displayMetrics.density.coerceAtLeast(1f)
        if (top <= 0) top = (sys.top / dens).roundToInt()
        if (bottom <= 0) bottom = (sys.bottom / dens).roundToInt()
        if (left <= 0) left = (sys.left / dens).roundToInt()
        if (right <= 0) right = (sys.right / dens).roundToInt()
      }
    }
    if (top <= 0 && isPortraitViewport) {
      val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
      if (resId > 0) {
        val px = context.resources.getDimensionPixelSize(resId)
        val dens = context.resources.displayMetrics.density.coerceAtLeast(1f)
        top = (px / dens).roundToInt()
      }
    }
    return listOf(top.coerceAtLeast(0), bottom.coerceAtLeast(0), left.coerceAtLeast(0), right.coerceAtLeast(0))
  }

  fun loadProtectedPage(target: WebView, preloadedHtml: String? = null) {
    val baseUrl = AssetVault.baseUrlFor(mode)
    val rawHtml = preloadedHtml ?: AssetVault.loadHtml(context, mode)
    val htmlToLoad =
      if (mode == AppMode.MOBILE) {
        val ins = resolveInitialInsets()
        lastAppliedInsets = ins
        AssetVault.injectSafeAreaInsets(rawHtml, ins[0], ins[1], ins[2], ins[3])
      } else {
        rawHtml
      }
    target.loadDataWithBaseURL(baseUrl, htmlToLoad, "text/html", "UTF-8", baseUrl)
  }

  val webView =
    remember(mode, renderGeneration) {
      pageLoaded = false
      WebView(context).apply {
        layoutParams =
          ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
          )
        setBackgroundColor(if (mode == AppMode.TV) AndroidColor.TRANSPARENT else AndroidColor.BLACK)
        setLayerType(View.LAYER_TYPE_NONE, null)
        overScrollMode = View.OVER_SCROLL_NEVER
        isHorizontalScrollBarEnabled = false
        isVerticalScrollBarEnabled = false
        isFocusable = true
        isFocusableInTouchMode = true
        // Suppress Android's native Copy / Select All / Share bar everywhere except text inputs (e.g. M3U URL box).
        setOnLongClickListener {
          val hitType = hitTestResult?.type ?: WebView.HitTestResult.UNKNOWN_TYPE
          hitType != WebView.HitTestResult.EDIT_TEXT_TYPE && !inputActiveRef.get()
        }

        settings.apply {
          javaScriptEnabled = true
          domStorageEnabled = true
          mediaPlaybackRequiresUserGesture = false
          mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
          allowFileAccess = true
          allowContentAccess = true
          @Suppress("DEPRECATION")
          allowFileAccessFromFileURLs = true
          @Suppress("DEPRECATION")
          allowUniversalAccessFromFileURLs = true
          cacheMode = WebSettings.LOAD_DEFAULT
          useWideViewPort = true
          loadWithOverviewMode = true
          setSupportZoom(false)
          builtInZoomControls = false
          displayZoomControls = false
          textZoom = 100
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        }

        val bridge =
          RrAndroidBridge(
            getRemoteJson = { latestJson },
            onSwitchMode = { post { latestSwitchMode() } },
            onOpenExternalUrl = { url -> post { latestOpenExternal(url) } },
            onFullscreenChanged = { fs -> post { latestFullscreen(fs) } },
            onInputActiveChanged = { active ->
              inputActiveRef.set(active)
              latestInputActive(active)
              post {
                if (disposedFlag.get()) return@post
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                val insetsCtrl = ViewCompat.getWindowInsetsController(this)
                if (active) {
                  requestFocus()
                  insetsCtrl?.show(WindowInsetsCompat.Type.ime())
                  imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                } else {
                  insetsCtrl?.hide(WindowInsetsCompat.Type.ime())
                  imm?.hideSoftInputFromWindow(windowToken, 0)
                }
              }
            },
            onExitRequested = { post { latestExit() } },
            onFetchTextResult = { reqId, body ->
              post {
                if (!disposedFlag.get()) {
                  val idJs = JSONObject.quote(reqId)
                  val bodyJs = if (body != null) JSONObject.quote(body) else "null"
                  runCatching {
                    evaluateJavascript(
                      "window.__rrOnNativeFetch && window.__rrOnNativeFetch($idJs, $bodyJs);",
                      null,
                    )
                  }
                }
              }
            },
            onClearCacheRequested = {
              post {
                runCatching { clearCache(true) }
                runCatching { WebStorage.getInstance().deleteAllData() }
                thread(isDaemon = true, name = "rr-cache-clear") {
                  CacheHygiene.clearAllCache(context)
                  PlaylistDiskCache.clearAll(context)
                  logoCache.clearAll()
                }
              }
            },
            onReloadRequested = {
              post {
                if (!disposedFlag.get()) {
                  pageLoaded = false
                  loadProtectedPage(this)
                }
              }
            },
            getCachedPlaylistText = { PlaylistDiskCache.getMemory(mode) },
            onSaveCachedPlaylist = { txt -> PlaylistDiskCache.save(context, mode, txt) },
            onReadyNotified = { post { if (!disposedFlag.get()) latestInitialReady() } },
            onPreloadLogos = { urlsJson -> logoCache.preloadFromJson(urlsJson) },
            onSyncPlaylistLogos = { sig, urlsJson -> logoCache.syncPlaylistLogos(sig, urlsJson) },
            onFocusInlineInput = { normX, normY ->
              inputActiveRef.set(true)
              latestInputActive(true)
              postDelayed({
                if (disposedFlag.get() || !inputActiveRef.get()) return@postDelayed
                requestFocus()
                val w = width
                val h = height
                if (w > 0 && h > 0) {
                  val x = normX.coerceIn(0.02f, 0.98f) * w
                  val y = normY.coerceIn(0.02f, 0.98f) * h
                  val downTime = SystemClock.uptimeMillis()
                  val downEvent =
                    MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0).apply {
                      source = InputDevice.SOURCE_TOUCHSCREEN
                    }
                  val upEvent =
                    MotionEvent.obtain(downTime, downTime + 12L, MotionEvent.ACTION_UP, x, y, 0).apply {
                      source = InputDevice.SOURCE_TOUCHSCREEN
                    }
                  try {
                    dispatchTouchEvent(downEvent)
                    dispatchTouchEvent(upEvent)
                  } finally {
                    downEvent.recycle()
                    upEvent.recycle()
                  }
                }
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                postDelayed({
                  if (!disposedFlag.get() && inputActiveRef.get()) {
                    requestFocus()
                    val imeVisible =
                      ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                    if (!imeVisible) {
                      ViewCompat.getWindowInsetsController(this)?.show(WindowInsetsCompat.Type.ime())
                      imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                    }
                  }
                }, 110L)
                postDelayed({
                  if (!disposedFlag.get() && inputActiveRef.get()) {
                    val imeVisible =
                      ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                    if (!imeVisible) {
                      requestFocus()
                      imm?.restartInput(this)
                      imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                    }
                  }
                }, 260L)
              }, 40L)
            },
            onOpenTvInput = { kind, currentVal ->
              if (tvInputProxy != null) {
                inputActiveRef.set(true)
                latestInputActive(true)
                tvInputProxy.open(kind, currentVal)
              }
            },
            onCloseTvInput = {
              post {
                if (!disposedFlag.get()) {
                  tvInputProxy?.close(submit = false, notifyJs = false)
                }
              }
            },
          )
        addJavascriptInterface(bridge, "Android")
        if (tvPlayer != null) {
          activeTvWebView[0] = this
          addJavascriptInterface(
            TvMediaBridge(
              onPlayStream = { url, token -> tvPlayer.playStream(url, token) },
              onStopStream = { tvPlayer.stopStream() },
              onSetAspectMode = { aspect -> post { tvAspectMode = aspect } },
              onPreloadLogos = { urlsJson -> logoCache.preloadFromJson(urlsJson) },
              onSyncPlaylistLogos = { sig, urlsJson -> logoCache.syncPlaylistLogos(sig, urlsJson) },
            ),
            "AndroidTvPlayer",
          )
        }

        webViewClient =
          object : WebViewClient() {
            override fun shouldInterceptRequest(
              view: WebView?,
              request: WebResourceRequest?,
            ): WebResourceResponse? {
              if (request != null && request.method.equals("GET", ignoreCase = true)) {
                val u = request.url?.toString()
                if (!u.isNullOrEmpty()) {
                  logoCache.interceptRequest(u)?.let { return it }
                }
              }
              return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
              view: WebView?,
              request: WebResourceRequest?,
            ): Boolean {
              val url = request?.url?.toString() ?: return false
              if (url.startsWith("file://") || url.startsWith("about:") || url.startsWith("data:")) return false
              latestOpenExternal(url)
              return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
              super.onPageFinished(view, url)
              if (url != null && url != "about:blank") {
                val ins = latestInsetsTuple
                view?.evaluateJavascript(
                  "(function(s){s.setProperty('--rr-sat','${ins[0]}px');s.setProperty('--rr-sab','${ins[1]}px');s.setProperty('--rr-sal','${ins[2]}px');s.setProperty('--rr-sar','${ins[3]}px');})(document.documentElement.style);",
                  null,
                )
                pageLoaded = true
                view?.onResume()
                view?.resumeTimers()
                view?.requestFocus()
                latestInitialReady()
              }
            }

            override fun onRenderProcessGone(
              view: WebView?,
              detail: RenderProcessGoneDetail?,
            ): Boolean {
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                pageLoaded = false
                renderGeneration += 1
                return true
              }
              return super.onRenderProcessGone(view, detail)
            }
          }

        webChromeClient =
          object : WebChromeClient() {
            override fun onShowFileChooser(
              webView: WebView?,
              filePathCallback: ValueCallback<Array<Uri>>?,
              fileChooserParams: FileChooserParams?,
            ): Boolean {
              pendingFileCallback?.onReceiveValue(null)
              pendingFileCallback = filePathCallback
              return try {
                filePickerLauncher.launch(arrayOf("*/*"))
                true
              } catch (_: Exception) {
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = null
                false
              }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
              if (customView != null) {
                callback?.onCustomViewHidden()
                return
              }
              customView = view
              customViewCallback = callback
              latestFullscreen(true)
            }

            override fun onHideCustomView() {
              customView = null
              customViewCallback?.onCustomViewHidden()
              customViewCallback = null
              latestFullscreen(false)
            }
          }

        onResume()
        resumeTimers()
      }
    }

  LaunchedEffect(webView, mode, renderGeneration) {
    val html =
      withContext(Dispatchers.IO) {
        PlaylistDiskCache.preloadIntoMemory(context, mode)
        AssetVault.loadHtml(context, mode)
      }
    var waited = 0
    while (!latestConfigCacheReady && waited < 400) {
      delay(10L)
      waited += 10
    }
    loadProtectedPage(webView, html)
    if (PlaylistDiskCache.getMemory(mode).isEmpty()) {
      withContext(Dispatchers.IO) {
        val cfg = runCatching { RemoteConfigParser.parse(latestJson) }.getOrNull() ?: return@withContext
        val fetched = PlaylistDiskCache.prefetchIfEmpty(context, mode, cfg)
        if (!fetched.isNullOrEmpty() && !disposedFlag.get()) {
          webView.post {
            if (!disposedFlag.get()) {
              runCatching {
                webView.evaluateJavascript(
                  "window.__rrOnNativePlaylistPrefetch && window.__rrOnNativePlaylistPrefetch();",
                  null,
                )
              }
            }
          }
        }
      }
    }
  }

  DisposableEffect(webView) {
    onWebViewReady(webView)
    onDispose {
      disposedFlag.set(true)
      if (activeTvWebView[0] === webView) activeTvWebView[0] = null
      onInputActiveChanged(false)
      onFullscreenChanged(false)
      onWebViewDisposed(webView)
      pendingFileCallback?.onReceiveValue(null)
      pendingFileCallback = null
      runCatching { webView.onPause() }
      runCatching { webView.stopLoading() }
      runCatching { webView.loadUrl("about:blank") }
      runCatching { (webView.parent as? ViewGroup)?.removeView(webView) }
      runCatching { webView.removeAllViews() }
      webView.post {
        runCatching { webView.destroy() }
      }
      thread(isDaemon = true, name = "rr-cache-prune") {
        CacheHygiene.pruneIfOversized(context)
      }
    }
  }

  LaunchedEffect(rawConfigJson, pageLoaded) {
    if (pageLoaded && !disposedFlag.get()) {
      val quoted = JSONObject.quote(rawConfigJson)
      runCatching {
        webView.evaluateJavascript(
          "window.__rrApplyRemoteConfig && window.__rrApplyRemoteConfig($quoted);",
          null,
        )
      }
    }
  }

  LaunchedEffect(isPausedByOverlay, pageLoaded) {
    if (pageLoaded && !disposedFlag.get()) {
      runCatching {
        webView.evaluateJavascript(
          "window.__rrSetOverlayPaused && window.__rrSetOverlayPaused($isPausedByOverlay);",
          null,
        )
      }
    }
  }

  LaunchedEffect(targetTopDp, targetBottomDp, targetLeftDp, targetRightDp, pageLoaded) {
    if (!pageLoaded || disposedFlag.get()) return@LaunchedEffect
    val current = listOf(targetTopDp, targetBottomDp, targetLeftDp, targetRightDp)
    if (lastAppliedInsets == current) return@LaunchedEffect
    lastAppliedInsets = current
    runCatching {
      webView.evaluateJavascript(
        "(function(s){s.setProperty('--rr-sat','${current[0]}px');s.setProperty('--rr-sab','${current[1]}px');s.setProperty('--rr-sal','${current[2]}px');s.setProperty('--rr-sar','${current[3]}px');})(document.documentElement.style);",
        null,
      )
    }
  }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(Color.Black)
        .testTag("player_webview_container"),
  ) {
    if (tvPlayer != null) {
      TvNativeVideoSurface(
        tvPlayer = tvPlayer,
        aspectMode = tvAspectMode,
        modifier = Modifier.fillMaxSize(),
      )
    }

    key(mode, renderGeneration) {
      AndroidView(
        factory = { webView },
        modifier = Modifier.fillMaxSize(),
      )
    }

    customView?.let { fsView ->
      AndroidView(
        factory = { fsView },
        modifier = Modifier.fillMaxSize(),
      )
    }

    if (tvInputProxy != null) {
      AndroidView(
        factory = { tvInputProxy.attachToContainer() },
        modifier = Modifier.size(1.dp).align(Alignment.TopStart),
      )
    }
  }
}
