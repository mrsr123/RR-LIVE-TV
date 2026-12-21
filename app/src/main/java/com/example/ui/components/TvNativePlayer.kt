package com.example.ui.components

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.BehindLiveWindowException
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.UnrecognizedInputFormatException
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol

@OptIn(UnstableApi::class)
class TvNativePlayer(
  context: Context,
  private val onStateChanged: (token: Int, state: String) -> Unit,
) {
  private val mainHandler = Handler(Looper.getMainLooper())
  private var currentToken = 0
  private var currentUrl = ""
  private var triedHlsFallback = false
  private var renderedFirstFrameForCurrent = false
  private var released = false
  private var pausedByLifecycle = false
  private var active = false
  private var bufferingSinceMs = 0L
  private var lastLiveSnapMs = 0L
  private var revealRunnable: Runnable? = null
  private var resumeFallbackRunnable: Runnable? = null

  private val isLowRam: Boolean = run {
    val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    (am?.isLowRamDevice == true) || ((am?.memoryClass ?: 64) <= 128)
  }

  // Prevent CDNs/proxies from serving stale HLS playlists that flash earlier live moments.
  private val freshManifestInterceptor = Interceptor { chain ->
    val req = chain.request()
    val path = req.url.encodedPath.lowercase()
    val query = req.url.encodedQuery?.lowercase().orEmpty()
    val isManifest =
      path.endsWith(".m3u8") ||
        path.endsWith(".m3u") ||
        path.endsWith(".mpd") ||
        query.contains("m3u8")
    val nextReq =
      if (isManifest) {
        req.newBuilder()
          .header("Cache-Control", "no-cache, no-store, must-revalidate")
          .header("Pragma", "no-cache")
          .build()
      } else {
        req
      }
    chain.proceed(nextReq)
  }

  private val streamClient: OkHttpClient =
    OkHttpClient.Builder()
      .protocols(listOf(Protocol.HTTP_1_1, Protocol.HTTP_2))
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .writeTimeout(10, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .retryOnConnectionFailure(true)
      .addInterceptor(freshManifestInterceptor)
      .connectionPool(ConnectionPool(if (isLowRam) 4 else 8, 120, TimeUnit.SECONDS))
      .build()

  private val dataSourceFactory =
    OkHttpDataSource.Factory(streamClient)
      .setUserAgent(
        "Mozilla/5.0 (Linux; Android 12; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
      )

  // Televizo-grade live TV cushion: enough buffer to eliminate repeated stalling on IPTV HLS/TS.
  private val loadControl =
    DefaultLoadControl.Builder()
      .setBufferDurationsMs(
        if (isLowRam) 15_000 else 22_000, // minBufferMs: smooth continuous playback
        if (isLowRam) 32_000 else 50_000, // maxBufferMs: handles bursty IPTV CDNs
        if (isLowRam) 1_400 else 1_200,   // bufferForPlaybackMs: snappy channel start without instant underrun
        if (isLowRam) 4_000 else 3_500,   // bufferForPlaybackAfterRebufferMs: solid recovery cushion
      )
      .setBackBuffer(0, false)            // no stale rewind buffer; saves RAM on Android 7 TV
      .setPrioritizeTimeOverSizeThresholds(true)
      .build()

  // Smart retry policy for transient IPTV segment drops so ExoPlayer recovers smoothly without tearing down.
  private val loadErrorPolicy =
    object : DefaultLoadErrorHandlingPolicy(8) {
      override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val base = super.getRetryDelayMsFor(loadErrorInfo)
        if (base == C.TIME_UNSET) return C.TIME_UNSET
        return (400L * (1L shl (loadErrorInfo.errorCount - 1).coerceIn(0, 3))).coerceAtMost(3_000L)
      }
    }

  private val extractorsFactory =
    DefaultExtractorsFactory()
      .setConstantBitrateSeekingEnabled(true)

  private val hlsMediaSourceFactory =
    HlsMediaSource.Factory(dataSourceFactory)
      // Full packet prep prevents Android 7 hardware decoder GOP flashes & A/V glitches on IPTV TS.
      .setAllowChunklessPreparation(false)
      .setLoadErrorHandlingPolicy(loadErrorPolicy)

  private val mediaSourceFactory =
    DefaultMediaSourceFactory(context.applicationContext, extractorsFactory)
      .setDataSourceFactory(dataSourceFactory)
      .setLoadErrorHandlingPolicy(loadErrorPolicy)

  private val renderersFactory =
    DefaultRenderersFactory(context.applicationContext)
      .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
      .setEnableDecoderFallback(true)

  private val liveConfig =
    MediaItem.LiveConfiguration.Builder()
      // Lock 1.0x speed so variable IPTV segment timing never warps speed or triggers stall loops.
      .setMinPlaybackSpeed(1.0f)
      .setMaxPlaybackSpeed(1.0f)
      .build()

  val exoPlayer: ExoPlayer =
    ExoPlayer.Builder(context.applicationContext, renderersFactory)
      .setMediaSourceFactory(mediaSourceFactory)
      .setLoadControl(loadControl)
      .build()
      .apply {
        setAudioAttributes(
          AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build(),
          true,
        )
        setHandleAudioBecomingNoisy(true)
        playWhenReady = true
      }

  val playerView: PlayerView =
    PlayerView(context).apply {
      useController = false
      setKeepContentOnPlayerReset(false)
      setShutterBackgroundColor(AndroidColor.BLACK)
      resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
      player = exoPlayer
    }

  // Opaque native black shutter directly above PlayerView's SurfaceView prevents old-channel
  // frame flashes on Android 7-15 TV hardware overlay planes during channel switches.
  private val shutterView: View =
    View(context).apply {
      setBackgroundColor(AndroidColor.BLACK)
      isClickable = false
      isFocusable = false
      visibility = View.VISIBLE
    }

  val containerView: FrameLayout =
    FrameLayout(context).apply {
      setBackgroundColor(AndroidColor.BLACK)
      addView(
        playerView,
        FrameLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.MATCH_PARENT,
        ),
      )
      addView(
        shutterView,
        FrameLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.MATCH_PARENT,
        ),
      )
    }

  private val listener =
    object : Player.Listener {
      override fun onPlaybackStateChanged(playbackState: Int) {
        if (released || currentToken == 0) return
        if (playbackState != Player.STATE_IDLE && !isCurrentMediaItemMatching()) return
        when (playbackState) {
          Player.STATE_BUFFERING -> {
            if (renderedFirstFrameForCurrent && bufferingSinceMs == 0L) {
              bufferingSinceMs = SystemClock.elapsedRealtime()
            }
            onStateChanged(currentToken, "buffering")
          }
          Player.STATE_READY -> {
            val stallMs = consumeBufferingDurationMs()
            if (maybeSnapToLiveEdge(stallMs)) {
              return
            }
            if (exoPlayer.playWhenReady && ((renderedFirstFrameForCurrent && shutterView.visibility != View.VISIBLE) || isAudioOnlyReady())) {
              onStateChanged(currentToken, "playing")
            }
          }
          Player.STATE_ENDED -> {
            bufferingSinceMs = 0L
            onStateChanged(currentToken, "ended")
          }
          Player.STATE_IDLE -> bufferingSinceMs = 0L
        }
      }

      override fun onTracksChanged(tracks: Tracks) {
        if (released || currentToken == 0 || !isCurrentMediaItemMatching()) return
        if (exoPlayer.playWhenReady && isAudioOnlyReady()) {
          onStateChanged(currentToken, "playing")
        }
      }

      override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (released || currentToken == 0 || !isCurrentMediaItemMatching()) return
        if (isPlaying && ((renderedFirstFrameForCurrent && shutterView.visibility != View.VISIBLE) || isAudioOnlyReady())) {
          val stallMs = consumeBufferingDurationMs()
          if (maybeSnapToLiveEdge(stallMs)) {
            return
          }
          onStateChanged(currentToken, "playing")
        }
      }

      override fun onRenderedFirstFrame() {
        if (released || currentToken == 0 || !isCurrentMediaItemMatching()) return
        if (exoPlayer.playbackState == Player.STATE_IDLE) return
        renderedFirstFrameForCurrent = true
        scheduleReveal(currentToken)
      }

      override fun onPlayerError(error: PlaybackException) {
        if (released || currentToken == 0 || !isCurrentMediaItemMatching()) return
        if (isBehindLiveWindow(error)) {
          cancelPendingReveals()
          setShutterVisible(true)
          renderedFirstFrameForCurrent = false
          exoPlayer.seekToDefaultPosition()
          exoPlayer.prepare()
          exoPlayer.playWhenReady = !pausedByLifecycle
          return
        }
        if (!triedHlsFallback && currentUrl.isNotBlank() && shouldFallbackToHls(error)) {
          cancelPendingReveals()
          setShutterVisible(true)
          triedHlsFallback = true
          prepareUrl(currentUrl, forceHls = true, token = currentToken)
          return
        }
        cancelPendingReveals()
        setShutterVisible(true)
        renderedFirstFrameForCurrent = false
        onStateChanged(currentToken, "error")
      }
    }

  init {
    exoPlayer.addListener(listener)
  }

  fun playStream(url: String, token: Int) {
    runOnMain {
      if (released) return@runOnMain
      cancelPendingReveals()
      setShutterVisible(true)
      renderedFirstFrameForCurrent = false
      bufferingSinceMs = 0L
      lastLiveSnapMs = 0L
      // Detach token before tearing down previous channel so leftover callbacks are ignored.
      currentToken = 0
      exoPlayer.playWhenReady = false
      if (exoPlayer.mediaItemCount > 0 || exoPlayer.playbackState != Player.STATE_IDLE) {
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
      }
      currentToken = token
      currentUrl = url.trim()
      triedHlsFallback = false
      active = currentUrl.isNotEmpty()
      if (!active) {
        currentToken = 0
        return@runOnMain
      }
      val looksHls = looksLikeHls(currentUrl)
      if (looksHls) triedHlsFallback = true
      prepareUrl(currentUrl, forceHls = looksHls, token = token)
    }
  }

  fun stopStream() {
    runOnMain {
      if (released) return@runOnMain
      cancelPendingReveals()
      setShutterVisible(true)
      val hadWork = active || exoPlayer.mediaItemCount > 0 || exoPlayer.playbackState != Player.STATE_IDLE
      active = false
      currentToken = 0
      renderedFirstFrameForCurrent = false
      bufferingSinceMs = 0L
      lastLiveSnapMs = 0L
      exoPlayer.playWhenReady = false
      if (hadWork) {
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
      }
    }
  }

  fun setPaused(paused: Boolean) {
    runOnMain {
      if (released) return@runOnMain
      pausedByLifecycle = paused
      if (paused) {
        cancelPendingReveals()
        setShutterVisible(true)
        exoPlayer.pause()
      } else if (active && currentUrl.isNotEmpty()) {
        cancelPendingReveals()
        setShutterVisible(true)
        renderedFirstFrameForCurrent = false
        if (exoPlayer.playbackState == Player.STATE_IDLE || exoPlayer.playbackState == Player.STATE_ENDED) {
          exoPlayer.prepare()
        } else {
          // Jump cleanly to live edge on resume so earlier live moments do not flash.
          runCatching {
            if (exoPlayer.isCurrentMediaItemLive) {
              exoPlayer.seekToDefaultPosition()
            }
          }
          scheduleResumeFallbackReveal(currentToken)
        }
        exoPlayer.play()
      }
    }
  }

  fun release() {
    runOnMain {
      if (released) return@runOnMain
      released = true
      active = false
      cancelPendingReveals()
      setShutterVisible(true)
      runCatching { exoPlayer.removeListener(listener) }
      runCatching { playerView.player = null }
      runCatching { exoPlayer.stop() }
      runCatching { exoPlayer.clearMediaItems() }
      runCatching { exoPlayer.release() }
      runCatching { streamClient.dispatcher.executorService.shutdown() }
      runCatching { streamClient.connectionPool.evictAll() }
    }
  }

  private fun setShutterVisible(visible: Boolean) {
    shutterView.visibility = if (visible) View.VISIBLE else View.GONE
  }

  private fun cancelPendingReveals() {
    revealRunnable?.let { mainHandler.removeCallbacks(it) }
    revealRunnable = null
    resumeFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
    resumeFallbackRunnable = null
  }

  private fun isCurrentMediaItemMatching(): Boolean =
    currentToken != 0 && exoPlayer.currentMediaItem?.mediaId == currentToken.toString()

  private fun scheduleReveal(expectedToken: Int) {
    revealRunnable?.let { mainHandler.removeCallbacks(it) }
    resumeFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
    resumeFallbackRunnable = null
    val r = Runnable {
      revealRunnable = null
      if (released || currentToken != expectedToken || !renderedFirstFrameForCurrent || !isCurrentMediaItemMatching()) {
        return@Runnable
      }
      setShutterVisible(false)
      if (exoPlayer.playWhenReady) {
        onStateChanged(expectedToken, "playing")
      }
    }
    revealRunnable = r
    // Wait briefly so the new frame is committed to the hardware plane before uncovering it.
    mainHandler.postDelayed(r, 48L)
  }

  private fun scheduleResumeFallbackReveal(expectedToken: Int) {
    resumeFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
    if (expectedToken == 0) return
    val r = Runnable {
      resumeFallbackRunnable = null
      if (released || currentToken != expectedToken || pausedByLifecycle || !isCurrentMediaItemMatching()) {
        return@Runnable
      }
      if (exoPlayer.playbackState == Player.STATE_READY && exoPlayer.playWhenReady) {
        renderedFirstFrameForCurrent = true
        setShutterVisible(false)
        onStateChanged(expectedToken, "playing")
      }
    }
    resumeFallbackRunnable = r
    mainHandler.postDelayed(r, 1_200L)
  }

  private fun looksLikeHls(url: String): Boolean {
    val l = url.lowercase()
    return l.contains(".m3u8") ||
      l.contains("format=m3u8") ||
      l.contains("type=m3u8") ||
      l.contains("output=m3u8") ||
      l.contains("/hls/")
  }

  private fun prepareUrl(url: String, forceHls: Boolean, token: Int) {
    renderedFirstFrameForCurrent = false
    val builder =
      MediaItem.Builder()
        .setMediaId(token.toString())
        .setUri(Uri.parse(url))
        .setLiveConfiguration(liveConfig)
    if (forceHls) {
      builder.setMimeType(MimeTypes.APPLICATION_M3U8)
      val source = hlsMediaSourceFactory.createMediaSource(builder.build())
      exoPlayer.setMediaSource(source, true)
    } else {
      if (url.contains(".mpd", ignoreCase = true)) {
        builder.setMimeType(MimeTypes.APPLICATION_MPD)
      }
      exoPlayer.setMediaItem(builder.build(), true)
    }
    exoPlayer.prepare()
    exoPlayer.playWhenReady = !pausedByLifecycle
  }

  private fun consumeBufferingDurationMs(): Long {
    val start = bufferingSinceMs
    if (start <= 0L) return 0L
    bufferingSinceMs = 0L
    return (SystemClock.elapsedRealtime() - start).coerceAtLeast(0L)
  }

  // If a live stream froze and recovered behind the broadcast edge, jump straight to live.
  private fun maybeSnapToLiveEdge(stallMs: Long): Boolean {
    if (stallMs < 2_500L || !exoPlayer.isCurrentMediaItemLive) return false
    val now = SystemClock.elapsedRealtime()
    if (now - lastLiveSnapMs < 10_000L) return false
    val liveOffset = exoPlayer.currentLiveOffset
    if (liveOffset == C.TIME_UNSET || liveOffset <= 4_500L) return false
    lastLiveSnapMs = now
    return runCatching {
      exoPlayer.seekToDefaultPosition()
      true
    }.getOrDefault(false)
  }

  private fun isAudioOnlyReady(): Boolean {
    val tracks = exoPlayer.currentTracks
    return exoPlayer.playbackState == Player.STATE_READY &&
      !tracks.isEmpty &&
      tracks.groups.none { it.type == C.TRACK_TYPE_VIDEO }
  }

  private fun isBehindLiveWindow(error: PlaybackException): Boolean {
    if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) return true
    var cause: Throwable? = error.cause
    while (cause != null) {
      if (cause is BehindLiveWindowException) return true
      cause = cause.cause
    }
    return false
  }

  private fun shouldFallbackToHls(error: PlaybackException): Boolean {
    if (error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) return true
    var cause: Throwable? = error.cause
    while (cause != null) {
      if (cause is UnrecognizedInputFormatException) return true
      cause = cause.cause
    }
    return false
  }

  private fun runOnMain(block: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
  }
}

@OptIn(UnstableApi::class)
@Composable
fun TvNativeVideoSurface(
  tvPlayer: TvNativePlayer,
  aspectMode: String,
  modifier: Modifier = Modifier,
) {
  BoxWithConstraints(
    modifier = modifier.fillMaxSize().background(Color.Black),
    contentAlignment = Alignment.Center,
  ) {
    val targetRatio =
      when (aspectMode) {
        "16:9" -> 16f / 9f
        "4:3" -> 4f / 3f
        else -> null
      }
    val resizeMode =
      when (aspectMode) {
        "Fill" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        "Stretch", "16:9", "4:3" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
      }

    val viewModifier =
      if (targetRatio != null && maxWidth > 0.dp && maxHeight > 0.dp) {
        val containerRatio = maxWidth.value / maxHeight.value
        if (containerRatio > targetRatio) {
          Modifier.height(maxHeight).width(maxHeight * targetRatio)
        } else {
          Modifier.width(maxWidth).height(maxWidth / targetRatio)
        }
      } else {
        Modifier.fillMaxSize()
      }

    AndroidView(
      factory = {
        tvPlayer.playerView.resizeMode = resizeMode
        (tvPlayer.containerView.parent as? ViewGroup)?.removeView(tvPlayer.containerView)
        tvPlayer.containerView
      },
      update = {
        if (tvPlayer.playerView.resizeMode != resizeMode) {
          tvPlayer.playerView.resizeMode = resizeMode
        }
      },
      modifier = viewModifier,
    )
  }
}
