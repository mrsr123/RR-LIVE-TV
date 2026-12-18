package com.example.ui.components

import android.content.Context
import android.content.res.Configuration
import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.view.View
import android.view.ViewGroup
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.AppMode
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
  private const val MAX_CACHE_BYTES = 8L * 1024L * 1024L
  private const val TARGET_CACHE_BYTES = 2L * 1024L * 1024L

  fun pruneIfOversized(context: Context) {
    val appCtx = context.applicationContext
    val dirs = buildList {
      add(appCtx.cacheDir)
      add(appCtx.codeCacheDir)
      appCtx.externalCacheDir?.let { add(it) }
      val webViewDir = File(appCtx.applicationInfo.dataDir, "app_webview")
      add(File(webViewDir, "Default/Cache"))
      add(File(webViewDir, "Default/Code Cache"))
      add(File(webViewDir, "Default/GPUCache"))
      add(File(webViewDir, "Default/Media Cache"))
      add(File(webViewDir, "Default/Service Worker"))
      add(File(webViewDir, "Cache"))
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
        if (!resp.isSuccessful) null else resp.body?.string()
      }
    } catch (_: Exception) {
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
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RrWebViewContainer(
  mode: AppMode,
  rawConfigJson: String,
  isPausedByOverlay: Boolean,
  isFullscreen: Boolean,
  onSwitchMode: () -> Unit,
  onOpenExternalUrl: (String) -> Unit,
  onFullscreenChanged: (Boolean) -> Unit,
  onInputActiveChanged: (Boolean) -> Unit,
  onExitRequested: () -> Unit,
  onWebViewReady: (WebView) -> Unit,
  onWebViewDisposed: (WebView) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val density = LocalDensity.current
  val isPortraitViewport =
    LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
  val safeInsets = WindowInsets.safeDrawing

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
  val latestSwitchMode by rememberUpdatedState(onSwitchMode)
  val latestOpenExternal by rememberUpdatedState(onOpenExternalUrl)
  val latestFullscreen by rememberUpdatedState(onFullscreenChanged)
  val latestInputActive by rememberUpdatedState(onInputActiveChanged)
  val latestExit by rememberUpdatedState(onExitRequested)

  var pageLoaded by remember(mode) { mutableStateOf(false) }
  var renderGeneration by remember(mode) { mutableStateOf(0) }
  var lastAppliedInsets by remember(mode) { mutableStateOf<List<Int>?>(null) }
  var tvAspectMode by remember(mode) { mutableStateOf("Fit") }
  var isLifecyclePaused by remember(mode) { mutableStateOf(false) }
  val activeTvWebView = remember(mode) { arrayOfNulls<WebView>(1) }

  val tvLogoCache =
    remember(mode) {
      if (mode == AppMode.TV) TvLogoCache(context) else null
    }

  val tvPlayer =
    remember(mode) {
      if (mode == AppMode.TV) {
        TvNativePlayer(context) { token, state ->
          val wv = activeTvWebView[0] ?: return@TvNativePlayer
          val safeState = JSONObject.quote(state)
          wv.post {
            wv.evaluateJavascript(
              "window.__rrNativeState && window.__rrNativeState($token, $safeState);",
              null,
            )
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

  DisposableEffect(tvPlayer, tvLogoCache) {
    onDispose {
      tvPlayer?.release()
      tvLogoCache?.release()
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

  val webView =
    remember(mode, renderGeneration) {
      pageLoaded = false
      val assetUrl =
        when (mode) {
          AppMode.MOBILE -> "file:///android_asset/mobile.html"
          AppMode.TV -> "file:///android_asset/tv.html"
        }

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
            onInputActiveChanged = { active -> post { latestInputActive(active) } },
            onExitRequested = { post { latestExit() } },
            onFetchTextResult = { reqId, body ->
              post {
                val idJs = JSONObject.quote(reqId)
                val bodyJs = if (body != null) JSONObject.quote(body) else "null"
                evaluateJavascript(
                  "window.__rrOnNativeFetch && window.__rrOnNativeFetch($idJs, $bodyJs);",
                  null,
                )
              }
            },
            onClearCacheRequested = {
              post {
                runCatching { clearCache(true) }
                runCatching { WebStorage.getInstance().deleteAllData() }
                thread(isDaemon = true, name = "rr-cache-clear") {
                  CacheHygiene.clearAllCache(context)
                  tvLogoCache?.clearAll()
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
              onPreloadLogos = { urlsJson -> tvLogoCache?.preloadFromJson(urlsJson) },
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
              if (tvLogoCache != null && request != null && request.method.equals("GET", ignoreCase = true)) {
                val u = request.url?.toString()
                if (!u.isNullOrEmpty()) {
                  tvLogoCache.interceptRequest(u)?.let { return it }
                }
              }
              return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
              view: WebView?,
              request: WebResourceRequest?,
            ): Boolean {
              val url = request?.url?.toString() ?: return false
              if (url.startsWith("file://") || url.startsWith("about:")) return false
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
        loadUrl(assetUrl)
      }
    }

  DisposableEffect(webView) {
    onWebViewReady(webView)
    onDispose {
      onInputActiveChanged(false)
      onFullscreenChanged(false)
      onWebViewDisposed(webView)
      pendingFileCallback?.onReceiveValue(null)
      pendingFileCallback = null
      webView.stopLoading()
      webView.clearCache(false)
      (webView.parent as? ViewGroup)?.removeView(webView)
      webView.removeAllViews()
      webView.destroy()
      thread(isDaemon = true, name = "rr-cache-prune") {
        CacheHygiene.pruneIfOversized(context)
      }
    }
  }

  LaunchedEffect(rawConfigJson, pageLoaded) {
    if (pageLoaded) {
      val quoted = JSONObject.quote(rawConfigJson)
      webView.evaluateJavascript(
        "window.__rrApplyRemoteConfig && window.__rrApplyRemoteConfig($quoted);",
        null,
      )
    }
  }

  LaunchedEffect(isPausedByOverlay, pageLoaded) {
    if (pageLoaded) {
      webView.evaluateJavascript(
        "window.__rrSetOverlayPaused && window.__rrSetOverlayPaused($isPausedByOverlay);",
        null,
      )
    }
  }

  LaunchedEffect(targetTopDp, targetBottomDp, targetLeftDp, targetRightDp, pageLoaded) {
    if (!pageLoaded) return@LaunchedEffect
    val current = listOf(targetTopDp, targetBottomDp, targetLeftDp, targetRightDp)
    if (lastAppliedInsets == current) return@LaunchedEffect
    lastAppliedInsets = current
    webView.evaluateJavascript(
      "(function(s){s.setProperty('--rr-sat','${current[0]}px');s.setProperty('--rr-sab','${current[1]}px');s.setProperty('--rr-sal','${current[2]}px');s.setProperty('--rr-sar','${current[3]}px');})(document.documentElement.style);",
      null,
    )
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
  }
}
