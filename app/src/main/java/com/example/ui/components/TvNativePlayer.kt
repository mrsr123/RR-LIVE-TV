package com.example.ui.components

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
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
import androidx.media3.exoplayer.source.BehindLiveWindowException
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.UnrecognizedInputFormatException
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient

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

  private val isLowRam: Boolean = run {
    val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    (am?.isLowRamDevice == true) || ((am?.memoryClass ?: 64) <= 128)
  }

  private val streamClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(6, TimeUnit.SECONDS)
      .readTimeout(12, TimeUnit.SECONDS)
      .writeTimeout(8, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .retryOnConnectionFailure(true)
      .connectionPool(ConnectionPool(if (isLowRam) 4 else 6, 90, TimeUnit.SECONDS))
      .build()

  private val dataSourceFactory =
    OkHttpDataSource.Factory(streamClient)
      .setUserAgent(
        "Mozilla/5.0 (Linux; Android 12; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
      )

  private val loadControl =
    DefaultLoadControl.Builder()
      .setBufferDurationsMs(
        if (isLowRam) 10_000 else 14_000, // minBufferMs: smooth cushion without OOM
        if (isLowRam) 18_000 else 32_000, // maxBufferMs
        if (isLowRam) 900 else 750,       // bufferForPlaybackMs: Televizo-fast zap start
        2_000,                            // bufferForPlaybackAfterRebufferMs: stable recovery
      )
      .setBackBuffer(if (isLowRam) 0 else 3_000, false)
      .setPrioritizeTimeOverSizeThresholds(true)
      .build()

  private val extractorsFactory =
    DefaultExtractorsFactory()
      .setConstantBitrateSeekingEnabled(true)

  private val mediaSourceFactory =
    DefaultMediaSourceFactory(context.applicationContext, extractorsFactory)
      .setDataSourceFactory(dataSourceFactory)
      .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(6))

  private val renderersFactory =
    DefaultRenderersFactory(context.applicationContext)
      .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
      .setEnableDecoderFallback(true)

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

  private val listener =
    object : Player.Listener {
      override fun onPlaybackStateChanged(playbackState: Int) {
        if (released || currentToken == 0) return
        when (playbackState) {
          Player.STATE_BUFFERING -> onStateChanged(currentToken, "buffering")
          Player.STATE_READY ->
            if (exoPlayer.playWhenReady && (renderedFirstFrameForCurrent || isAudioOnlyReady())) {
              onStateChanged(currentToken, "playing")
            }
          Player.STATE_ENDED -> onStateChanged(currentToken, "ended")
          Player.STATE_IDLE -> Unit
        }
      }

      override fun onTracksChanged(tracks: Tracks) {
        if (released || currentToken == 0) return
        if (exoPlayer.playWhenReady && isAudioOnlyReady()) {
          onStateChanged(currentToken, "playing")
        }
      }

      override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (released || currentToken == 0) return
        if (isPlaying && (renderedFirstFrameForCurrent || isAudioOnlyReady())) {
          onStateChanged(currentToken, "playing")
        }
      }

      override fun onRenderedFirstFrame() {
        if (released || currentToken == 0) return
        renderedFirstFrameForCurrent = true
        if (exoPlayer.playWhenReady) {
          onStateChanged(currentToken, "playing")
        }
      }

      override fun onPlayerError(error: PlaybackException) {
        if (released || currentToken == 0) return
        if (isBehindLiveWindow(error)) {
          renderedFirstFrameForCurrent = false
          exoPlayer.seekToDefaultPosition()
          exoPlayer.prepare()
          exoPlayer.playWhenReady = !pausedByLifecycle
          return
        }
        if (!triedHlsFallback && currentUrl.isNotBlank() && shouldFallbackToHls(error)) {
          triedHlsFallback = true
          prepareUrl(currentUrl, forceHls = true)
          return
        }
        onStateChanged(currentToken, "error")
      }
    }

  init {
    exoPlayer.addListener(listener)
  }

  fun playStream(url: String, token: Int) {
    runOnMain {
      if (released) return@runOnMain
      currentToken = token
      currentUrl = url.trim()
      triedHlsFallback = false
      renderedFirstFrameForCurrent = false
      active = currentUrl.isNotEmpty()
      exoPlayer.stop()
      exoPlayer.clearMediaItems()
      if (!active) {
        return@runOnMain
      }
      val looksHls =
        currentUrl.contains(".m3u8", ignoreCase = true) ||
          currentUrl.contains("format=m3u8", ignoreCase = true)
      if (looksHls) triedHlsFallback = true
      prepareUrl(currentUrl, forceHls = looksHls)
    }
  }

  fun stopStream() {
    runOnMain {
      if (released) return@runOnMain
      active = false
      currentToken = 0
      exoPlayer.playWhenReady = false
      exoPlayer.stop()
      exoPlayer.clearMediaItems()
    }
  }

  fun setPaused(paused: Boolean) {
    runOnMain {
      if (released) return@runOnMain
      pausedByLifecycle = paused
      if (paused) {
        exoPlayer.pause()
      } else if (active && currentUrl.isNotEmpty()) {
        if (exoPlayer.playbackState == Player.STATE_IDLE || exoPlayer.playbackState == Player.STATE_ENDED) {
          exoPlayer.prepare()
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
      exoPlayer.removeListener(listener)
      playerView.player = null
      exoPlayer.release()
      streamClient.dispatcher.executorService.shutdown()
      streamClient.connectionPool.evictAll()
    }
  }

  private fun prepareUrl(url: String, forceHls: Boolean) {
    renderedFirstFrameForCurrent = false
    val builder = MediaItem.Builder().setUri(Uri.parse(url))
    if (forceHls) {
      builder.setMimeType(MimeTypes.APPLICATION_M3U8)
    } else if (url.contains(".mpd", ignoreCase = true)) {
      builder.setMimeType(MimeTypes.APPLICATION_MPD)
    }
    exoPlayer.setMediaItem(builder.build(), true)
    exoPlayer.prepare()
    exoPlayer.playWhenReady = !pausedByLifecycle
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
        tvPlayer.playerView.apply { this.resizeMode = resizeMode }
      },
      update = { view ->
        if (view.resizeMode != resizeMode) {
          view.resizeMode = resizeMode
        }
      },
      modifier = viewModifier,
    )
  }
}
