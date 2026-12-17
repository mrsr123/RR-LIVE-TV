package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AdsConfig
import com.example.data.AppMode
import com.example.data.AppPreferences
import com.example.data.FirebaseRtdbRepository
import com.example.data.NoticeConfig
import com.example.data.RemoteConfig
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
    repository.startListening()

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
    repository.startListening()
    repository.refreshConfigNow()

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
    repository.registerInstallAndVisit(mode)
    if (isForeground) {
      startHeartbeatLoop(mode)
    }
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
    if (current != null && current.id > 0L) {
      prefs.setLastSeenNoticeId(current.id)
    }
    _uiState.update { it.copy(activeNotice = null, noticeRemainingSec = 0) }
    evaluatePendingPopups(_uiState.value.remoteConfig)
  }

  fun dismissAd() {
    adTimerJob?.cancel()
    adTimerJob = null
    val current = _uiState.value.activeAd
    if (current != null && current.id > 0L) {
      prefs.setLastSeenAdId(current.id)
    }
    _uiState.update { it.copy(activeAd = null, adRemainingSec = 0) }
  }

  private fun handleRemoteConfigUpdate(cfg: RemoteConfig) {
    _uiState.update { state ->
      val updatedNotice =
        if (!cfg.notice.enabled || cfg.maintenance.enabled) {
          noticeTimerJob?.cancel()
          null
        } else if (state.activeNotice != null && state.activeNotice.id == cfg.notice.id) {
          cfg.notice
        } else {
          state.activeNotice
        }

      val updatedAd =
        if (!cfg.ads.enabled || cfg.maintenance.enabled) {
          adTimerJob?.cancel()
          null
        } else if (state.activeAd != null && state.activeAd.id == cfg.ads.id) {
          cfg.ads
        } else {
          state.activeAd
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
    if (state.showModeSelector || state.selectedMode == null || cfg.maintenance.enabled) return

    val notice = cfg.notice
    val canShowNotice =
      notice.enabled &&
        notice.id > 0L &&
        notice.id != prefs.getLastSeenNoticeId() &&
        (notice.title.isNotBlank() || notice.text.isNotBlank())

    if (canShowNotice) {
      if (state.activeNotice?.id != notice.id) {
        showNoticeWithTimer(notice)
      }
      return
    }

    val ad = cfg.ads
    val canShowAd =
      ad.enabled &&
        ad.id > 0L &&
        ad.id != prefs.getLastSeenAdId() &&
        ad.imageUrl.isNotBlank() &&
        state.activeNotice == null

    if (canShowAd && state.activeAd?.id != ad.id) {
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
