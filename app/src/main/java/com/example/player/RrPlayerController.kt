package com.example.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.AspectRatioOption
import com.example.data.ChannelItem
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

data class RrPlaybackState(
  val isPlaying: Boolean = false,
  val isBuffering: Boolean = false,
  val hasError: Boolean = false,
  val noSignalCountdownSec: Int = 0,
  val isUserPaused: Boolean = false,
)

@OptIn(UnstableApi::class)
class RrPlayerController(
  context: Context,
  private val okHttpClient: OkHttpClient,
  private val onAutoNextRequested: () -> Unit,
) {

  private val appContext = context.applicationContext
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val mainHandler = Handler(Looper.getMainLooper())

  private val _state = MutableStateFlow(RrPlaybackState())
  val state: StateFlow<RrPlaybackState> = _state.asStateFlow()

  private var playerViewRef: WeakReference<PlayerView>? = null
  private var currentChannel: ChannelItem? = null
  private var currentAspectRatio: AspectRatioOption = AspectRatioOption.FIT
  private var isMaintenanceLocked: Boolean = false
  private var retryCount: Int = 0
  private var bufferWatchdogJob: Job? = null
  private var retryJob: Job? = null
  private var countdownJob: Job? = null

  private val loadControl =
    DefaultLoadControl.Builder()
      .setBufferDurationsMs(
        6_000,
        30_000,
        750,
        1_500,
      )
      .setPrioritizeTimeOverSizeThresholds(true)
      .build()

  val exoPlayer: ExoPlayer =
    ExoPlayer.Builder(appContext)
      .setLoadControl(loadControl)
      .setAudioAttributes(
        AudioAttributes.Builder()
          .setUsage(C.USAGE_MEDIA)
          .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
          .build(),
        true,
      )
      .build()
      .apply {
        addListener(
          object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
              if (isMaintenanceLocked) return
              when (playbackState) {
                Player.STATE_BUFFERING -> {
                  _state.update { it.copy(isBuffering = true, hasError = false) }
                  startBufferWatchdog()
                }
                Player.STATE_READY -> {
                  retryCount = 0
                  cancelWatchdogs()
                  _state.update {
                    it.copy(
                      isBuffering = false,
                      hasError = false,
                      noSignalCountdownSec = 0,
                      isPlaying = exoPlayer.playWhenReady,
                    )
                  }
                }
                Player.STATE_ENDED -> {
                  _state.update { it.copy(isBuffering = false, isPlaying = false) }
                  handleStreamStalled()
                }
                Player.STATE_IDLE -> {
                  _state.update { it.copy(isBuffering = false, isPlaying = false) }
                }
              }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
              if (isMaintenanceLocked) return
              _state.update { it.copy(isPlaying = isPlaying) }
              if (isPlaying) {
                retryCount = 0
                cancelWatchdogs()
                _state.update { it.copy(isBuffering = false, hasError = false, noSignalCountdownSec = 0) }
              }
            }

            override fun onPlayerError(error: PlaybackException) {
              Log.w(TAG, "Playback error on ${currentChannel?.name}: ${error.errorCodeName}", error)
              if (isMaintenanceLocked) return
              handleStreamStalled()
            }
          },
        )
      }

  fun attachPlayerView(view: PlayerView) {
    playerViewRef = WeakReference(view)
    if (view.player !== exoPlayer) {
      view.player = exoPlayer
    }
    applyResizeMode(view, currentAspectRatio)
  }

  fun setAspectRatio(option: AspectRatioOption) {
    currentAspectRatio = option
    playerViewRef?.get()?.let { applyResizeMode(it, option) }
  }

  private fun applyResizeMode(view: PlayerView, option: AspectRatioOption) {
    view.resizeMode =
      when (option) {
        AspectRatioOption.FIT, AspectRatioOption.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        AspectRatioOption.FILL, AspectRatioOption.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        AspectRatioOption.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
      }
  }

  fun playChannel(channel: ChannelItem, autoPlay: Boolean = true) {
    currentChannel = channel
    retryCount = 0
    cancelWatchdogs()

    if (isMaintenanceLocked) {
      enforceSilenceLocked()
      return
    }

    _state.update {
      it.copy(
        isBuffering = autoPlay,
        hasError = false,
        noSignalCountdownSec = 0,
        isUserPaused = !autoPlay,
      )
    }

    prepareAndPlay(channel, autoPlay)
  }

  fun retryCurrent() {
    val ch = currentChannel ?: return
    if (isMaintenanceLocked) return
    retryCount = 0
    cancelWatchdogs()
    _state.update { it.copy(isBuffering = true, hasError = false, noSignalCountdownSec = 0, isUserPaused = false) }
    prepareAndPlay(ch, autoPlay = true)
  }

  fun togglePlayPause(): Boolean {
    if (isMaintenanceLocked) return false
    val ch = currentChannel ?: return false
    if (exoPlayer.playbackState == Player.STATE_IDLE || exoPlayer.playerError != null) {
      prepareAndPlay(ch, autoPlay = true)
      _state.update { it.copy(isUserPaused = false) }
      return true
    }
    val nextPlay = !exoPlayer.playWhenReady
    exoPlayer.playWhenReady = nextPlay
    _state.update { it.copy(isUserPaused = !nextPlay, isPlaying = nextPlay && exoPlayer.playbackState == Player.STATE_READY) }
    return nextPlay
  }

  fun pauseForBackground() {
    cancelWatchdogs()
    exoPlayer.playWhenReady = false
    exoPlayer.pause()
    _state.update { it.copy(isPlaying = false, isBuffering = false) }
  }

  fun resumeFromBackground(shouldAutoPlay: Boolean) {
    if (isMaintenanceLocked) {
      enforceSilenceLocked()
      return
    }
    val ch = currentChannel ?: return
    if (!shouldAutoPlay || _state.value.isUserPaused) return
    if (exoPlayer.playbackState == Player.STATE_IDLE || exoPlayer.mediaItemCount == 0) {
      prepareAndPlay(ch, autoPlay = true)
    } else {
      exoPlayer.volume = 1f
      exoPlayer.playWhenReady = true
      exoPlayer.play()
    }
  }

  fun setMaintenancePaused(paused: Boolean) {
    if (paused == isMaintenanceLocked) {
      if (paused) enforceSilenceLocked()
      return
    }
    isMaintenanceLocked = paused
    if (paused) {
      enforceSilenceLocked()
    } else {
      exoPlayer.volume = 1f
      val ch = currentChannel
      if (ch != null && !_state.value.isUserPaused) {
        prepareAndPlay(ch, autoPlay = true)
      }
    }
  }

  private fun enforceSilenceLocked() {
    cancelWatchdogs()
    exoPlayer.volume = 0f
    exoPlayer.playWhenReady = false
    exoPlayer.stop()
    exoPlayer.clearMediaItems()
    _state.update {
      it.copy(
        isPlaying = false,
        isBuffering = false,
        hasError = false,
        noSignalCountdownSec = 0,
      )
    }
  }

  private fun prepareAndPlay(channel: ChannelItem, autoPlay: Boolean) {
    if (isMaintenanceLocked) return
    val headers = HashMap<String, String>(2)
    if (channel.userAgent.isNotBlank()) headers["User-Agent"] = channel.userAgent
    else headers["User-Agent"] = "RR-LIVE-TV/1.0.5 (Android)"
    if (channel.referer.isNotBlank()) headers["Referer"] = channel.referer

    val dataSourceFactory =
      OkHttpDataSource.Factory(okHttpClient)
        .setDefaultRequestProperties(headers)
    val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

    val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(channel.url))
    val lowerUrl = channel.url.lowercase()
    if (lowerUrl.contains(".m3u8")) {
      mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
    } else if (lowerUrl.contains(".mpd")) {
      mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
    }

    val mediaSource = mediaSourceFactory.createMediaSource(mediaItemBuilder.build())
    exoPlayer.volume = 1f
    exoPlayer.setMediaSource(mediaSource)
    exoPlayer.prepare()
    exoPlayer.playWhenReady = autoPlay
  }

  private fun startBufferWatchdog() {
    bufferWatchdogJob?.cancel()
    bufferWatchdogJob =
      scope.launch {
        delay(14_000L)
        if (!isMaintenanceLocked && exoPlayer.playbackState == Player.STATE_BUFFERING) {
          handleStreamStalled()
        }
      }
  }

  private fun handleStreamStalled() {
    if (isMaintenanceLocked || _state.value.isUserPaused) return
    val ch = currentChannel ?: return
    if (retryCount < 2) {
      retryCount += 1
      retryJob?.cancel()
      retryJob =
        scope.launch {
          delay(1_400L)
          if (!isMaintenanceLocked && currentChannel?.id == ch.id) {
            prepareAndPlay(ch, autoPlay = true)
          }
        }
      return
    }

    // Show clean No-Signal countdown and jump to next working channel
    if (countdownJob?.isActive == true) return
    countdownJob =
      scope.launch {
        _state.update { it.copy(isBuffering = false, hasError = true, noSignalCountdownSec = 6) }
        var sec = 6
        while (sec > 0 && isActive && !isMaintenanceLocked) {
          delay(1_000L)
          sec -= 1
          _state.update { it.copy(noSignalCountdownSec = sec) }
        }
        if (isActive && !isMaintenanceLocked && currentChannel?.id == ch.id) {
          _state.update { it.copy(noSignalCountdownSec = 0) }
          onAutoNextRequested()
        }
      }
  }

  private fun cancelWatchdogs() {
    bufferWatchdogJob?.cancel()
    bufferWatchdogJob = null
    retryJob?.cancel()
    retryJob = null
    countdownJob?.cancel()
    countdownJob = null
  }

  fun release() {
    cancelWatchdogs()
    mainHandler.removeCallbacksAndMessages(null)
    scope.cancel()
    playerViewRef?.get()?.player = null
    playerViewRef = null
    exoPlayer.release()
  }

  companion object {
    private const val TAG = "RrPlayerController"
  }
}
