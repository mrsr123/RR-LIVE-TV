package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AdsConfig
import com.example.data.AppMode
import com.example.data.AppPreferences
import com.example.data.FirebaseRtdbRepository
import com.example.data.NoticeConfig
import com.example.data.PlaylistDiskCache
import com.example.data.RemoteConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class RrUiState(
  val selectedMode: AppMode? = null,
  val showModeSelector: Boolean = false,
  val showSplash: Boolean = false,
  val isConfigCacheReady: Boolean = false,
  val showModeSwitcherDialog: Boolean = false,
  val remoteConfig: RemoteConfig = RemoteConfig(),
  val rawConfigJson: String = "{}",
  val activeNotice: NoticeConfig? = null,
  val noticeRemainingSec: Int = 0,
  val activeAd: AdsConfig? = null,
  val adRemainingSec: Int = 0,
) {
  val isMaintenanceActive: Boolean
    get() = remoteConfig.maintenance.enabled

  val shouldPausePlayback: Boolean
    get() = isMaintenanceActive
}

class RrViewModel(application: Application) : AndroidViewModel(application) {

  private val prefs = AppPreferences(application)
  private val repository = FirebaseRtdbRepository(prefs)

  private val initialMode = prefs.getAppMode()
  private val _uiState =
    MutableStateFlow(
      RrUiState(
        selectedMode = initialMode,
        showModeSelector = initialMode == null,
        showSplash = initialMode != null,
        isConfigCacheReady = initialMode == null,
        remoteConfig = repository.remoteConfig.value,
        rawConfigJson = repository.rawConfigJson.value,
      ),
    )
  val uiState: StateFlow<RrUiState> = _uiState.asStateFlow()

  private var heartbeatJob: Job? = null
  private var noticeTimerJob: Job? = null
  private var adTimerJob: Job? = null
  private var isForeground = false

  init {
    viewModelScope.launch(Dispatchers.IO) {
      if (initialMode == null) {
        delay(150L)
      } else {
        // Parse cached config & playlist off the main thread so frame 1 paints instantly on Android 7 TV.
        repository.preloadCachedConfig()
        _uiState.update {
          it.copy(
            isConfigCacheReady = true,
            rawConfigJson = repository.rawConfigJson.value,
            remoteConfig = repository.remoteConfig.value,
          )
        }
        val cachedPl = PlaylistDiskCache.preloadIntoMemory(application, initialMode)
        if (cachedPl.isEmpty()) {
          val cfgSnapshot = repository.remoteConfig.value
          viewModelScope.launch(Dispatchers.IO) {
            PlaylistDiskCache.prefetchIfEmpty(application, initialMode, cfgSnapshot)
          }
        }
      }
      repository.startListening()
    }

    viewModelScope.launch {
      repository.rawConfigJson.collect { raw ->
        _uiState.update { it.copy(rawConfigJson = raw) }
      }
    }

    viewModelScope.launch {
      repository.remoteConfig.collect { cfg ->
        handleRemoteConfigUpdate(cfg)
      }
    }
  }

  fun onAppForegrounded() {
    isForeground = true
    val showSelector = _uiState.value.showModeSelector
    viewModelScope.launch(Dispatchers.IO) {
      if (showSelector) delay(150L)
      repository.startListening()
      repository.refreshConfigNow()
    }

    val mode = _uiState.value.selectedMode
    if (mode != null) {
      repository.registerInstallAndVisit(mode)
      startHeartbeatLoop(mode)
    }
  }

  fun onAppBackgrounded() {
    isForeground = false
    heartbeatJob?.cancel()
    heartbeatJob = null
    repository.clearOnlinePresence()
  }

  fun selectMode(mode: AppMode) {
    prefs.setAppMode(mode)
    _uiState.update {
      it.copy(
        selectedMode = mode,
        showModeSelector = false,
        showModeSwitcherDialog = false,
      )
    }
    viewModelScope.launch(Dispatchers.IO) {
      repository.startListening()
      repository.registerInstallAndVisit(mode)
    }
    if (isForeground) {
      startHeartbeatLoop(mode)
    }
    evaluatePendingPopups(_uiState.value.remoteConfig)
  }

  fun dismissSplash() {
    if (!_uiState.value.showSplash) return
    _uiState.update { it.copy(showSplash = false) }
    evaluatePendingPopups(_uiState.value.remoteConfig)
  }

  fun openModeSwitcher() {
    _uiState.update { it.copy(showModeSwitcherDialog = true) }
  }

  fun dismissModeSwitcher() {
    _uiState.update { it.copy(showModeSwitcherDialog = false) }
  }

  fun dismissNotice() {
    noticeTimerJob?.cancel()
    noticeTimerJob = null
    val current = _uiState.value.activeNotice
    if (current != null) {
      prefs.setLastSeenNoticeId(current.effectiveId)
    }
    _uiState.update { it.copy(activeNotice = null, noticeRemainingSec = 0) }
    evaluatePendingPopups(_uiState.value.remoteConfig)
  }

  fun dismissAd() {
    adTimerJob?.cancel()
    adTimerJob = null
    val current = _uiState.value.activeAd
    if (current != null) {
      prefs.setLastSeenAdId(current.effectiveId)
    }
    _uiState.update { it.copy(activeAd = null, adRemainingSec = 0) }
  }

  private fun handleRemoteConfigUpdate(cfg: RemoteConfig) {
    _uiState.update { state ->
      val updatedNotice =
        if (!cfg.notice.enabled || !cfg.notice.hasContent || cfg.maintenance.enabled) {
          noticeTimerJob?.cancel()
          null
        } else if (state.activeNotice != null && state.activeNotice.effectiveId == cfg.notice.effectiveId) {
          cfg.notice
        } else {
          null
        }

      val updatedAd =
        if (!cfg.ads.enabled || !cfg.ads.hasContent || cfg.maintenance.enabled) {
          adTimerJob?.cancel()
          null
        } else if (state.activeAd != null && state.activeAd.effectiveId == cfg.ads.effectiveId) {
          cfg.ads
        } else {
          null
        }

      state.copy(
        remoteConfig = cfg,
        activeNotice = updatedNotice,
        activeAd = updatedAd,
      )
    }
    evaluatePendingPopups(cfg)
  }

  private fun evaluatePendingPopups(cfg: RemoteConfig) {
    val state = _uiState.value
    if (state.showSplash || state.showModeSelector || state.selectedMode == null || cfg.maintenance.enabled) return

    val notice = cfg.notice
    val noticeId = notice.effectiveId
    val canShowNotice =
      notice.enabled &&
        notice.hasContent &&
        noticeId != prefs.getLastSeenNoticeId()

    if (canShowNotice) {
      if (state.activeNotice?.effectiveId != noticeId) {
        showNoticeWithTimer(notice)
      }
      return
    }

    val ad = cfg.ads
    val adId = ad.effectiveId
    val canShowAd =
      ad.enabled &&
        ad.hasContent &&
        adId != prefs.getLastSeenAdId() &&
        state.activeNotice == null

    if (canShowAd && state.activeAd?.effectiveId != adId) {
      showAdWithTimer(ad)
    }
  }

  private fun showNoticeWithTimer(notice: NoticeConfig) {
    noticeTimerJob?.cancel()
    _uiState.update { it.copy(activeNotice = notice, noticeRemainingSec = notice.durationSec) }
    if (notice.durationSec > 0) {
      noticeTimerJob =
        viewModelScope.launch {
          var rem = notice.durationSec
          while (rem > 0 && isActive) {
            delay(1000L)
            rem -= 1
            _uiState.update { it.copy(noticeRemainingSec = rem) }
          }
          if (isActive) dismissNotice()
        }
    }
  }

  private fun showAdWithTimer(ad: AdsConfig) {
    adTimerJob?.cancel()
    _uiState.update { it.copy(activeAd = ad, adRemainingSec = ad.durationSec) }
    if (ad.durationSec > 0) {
      adTimerJob =
        viewModelScope.launch {
          var rem = ad.durationSec
          while (rem > 0 && isActive) {
            delay(1000L)
            rem -= 1
            _uiState.update { it.copy(adRemainingSec = rem) }
          }
          if (isActive) dismissAd()
        }
    }
  }

  private fun startHeartbeatLoop(mode: AppMode) {
    heartbeatJob?.cancel()
    heartbeatJob =
      viewModelScope.launch {
        while (isActive) {
          repository.sendOnlineHeartbeat(mode)
          delay(30_000L)
        }
      }
  }

  override fun onCleared() {
    super.onCleared()
    heartbeatJob?.cancel()
    noticeTimerJob?.cancel()
    adTimerJob?.cancel()
    repository.stopListening()
  }
}
