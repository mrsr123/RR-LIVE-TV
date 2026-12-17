package com.example.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AdsConfig
import com.example.data.AppLanguage
import com.example.data.AppMode
import com.example.data.AppPreferences
import com.example.data.AspectRatioOption
import com.example.data.CategoryItem
import com.example.data.ChannelItem
import com.example.data.FirebaseRtdbRepository
import com.example.data.MobileThemePreset
import com.example.data.NoticeConfig
import com.example.data.PlaylistRepository
import com.example.data.RemoteConfig
import com.example.player.RrPlaybackState
import com.example.player.RrPlayerController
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
  val activeNotice: NoticeConfig? = null,
  val noticeRemainingSec: Int = 0,
  val activeAd: AdsConfig? = null,
  val adRemainingSec: Int = 0,
  val channels: List<ChannelItem> = emptyList(),
  val categories: List<CategoryItem> = emptyList(),
  val isLoadingPlaylist: Boolean = true,
  val playlistSourceLabel: String = "",
  val playlistError: String? = null,
  val currentChannel: ChannelItem? = null,
  val activeCategory: String = "All",
  val searchQuery: String = "",
  val favoriteKeys: Set<String> = emptySet(),
  val recentKeys: List<String> = emptyList(),
  val language: AppLanguage = AppLanguage.BN,
  val themeId: String = "ruby",
  val autoPlay: Boolean = true,
  val isGridView: Boolean = true,
  val aspectRatio: AspectRatioOption = AspectRatioOption.FIT,
  val customPlaylistUrl: String = "",
  val customPlaylistFileName: String = "",
  val playback: RrPlaybackState = RrPlaybackState(),
  val isDeviceOffline: Boolean = false,
  val toastMessage: String? = null,
) {
  val isMaintenanceActive: Boolean
    get() = remoteConfig.maintenance.enabled

  val shouldPausePlayback: Boolean
    get() = isMaintenanceActive

  val activeTheme: MobileThemePreset
    get() = MobileThemePreset.byId(themeId)
}

class RrViewModel(application: Application) : AndroidViewModel(application) {

  private val prefs = AppPreferences(application)
  private val firebaseRepo = FirebaseRtdbRepository(prefs)
  private val playlistRepo = PlaylistRepository(application, prefs)

  val playerController =
    RrPlayerController(
      context = application,
      okHttpClient = playlistRepo.httpClient,
      onAutoNextRequested = { nextChannel(showFeedback = false) },
    )

  private val initialMode = prefs.getAppMode()
  private val initialRatioIdx = prefs.getAspectRatioIndex().coerceIn(0, AspectRatioOption.entries.lastIndex)
  private val initialAspectRatio = AspectRatioOption.entries[initialRatioIdx]

  private val _uiState =
    MutableStateFlow(
      RrUiState(
        selectedMode = initialMode,
        showModeSelector = initialMode == null,
        remoteConfig = firebaseRepo.remoteConfig.value,
        favoriteKeys = prefs.getFavoriteKeys().toSet(),
        recentKeys = prefs.getRecentKeys(),
        language = prefs.getLanguage(),
        themeId = prefs.getThemeId(),
        autoPlay = prefs.isAutoPlayEnabled(),
        isGridView = prefs.isGridView(),
        aspectRatio = initialAspectRatio,
        customPlaylistUrl = prefs.getCustomPlaylistUrl().orEmpty(),
        customPlaylistFileName = prefs.getCustomPlaylistFileName().orEmpty(),
        isDeviceOffline = !checkNetworkOnline(application),
      ),
    )
  val uiState: StateFlow<RrUiState> = _uiState.asStateFlow()

  private var heartbeatJob: Job? = null
  private var noticeTimerJob: Job? = null
  private var adTimerJob: Job? = null
  private var toastJob: Job? = null
  private var playlistRefreshJob: Job? = null
  private var lastPlaylistSignature: String = ""
  private var isForeground = false

  private val connectivityManager =
    application.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
  private val networkCallback =
    object : ConnectivityManager.NetworkCallback() {
      override fun onAvailable(network: Network) {
        val wasOffline = _uiState.value.isDeviceOffline
        _uiState.update { it.copy(isDeviceOffline = false) }
        if (wasOffline) {
          if (_uiState.value.channels.isEmpty()) {
            triggerPlaylistRefresh(_uiState.value.remoteConfig, force = true)
          } else if (!_uiState.value.isMaintenanceActive) {
            playerController.retryCurrent()
          }
        }
      }

      override fun onLost(network: Network) {
        _uiState.update { it.copy(isDeviceOffline = !checkNetworkOnline(getApplication())) }
      }
    }

  init {
    playerController.setAspectRatio(initialAspectRatio)
    firebaseRepo.startListening()
    registerNetworkMonitor()

    viewModelScope.launch {
      playerController.state.collect { pState ->
        _uiState.update { it.copy(playback = pState) }
      }
    }

    viewModelScope.launch {
      firebaseRepo.remoteConfig.collect { cfg ->
        handleRemoteConfigUpdate(cfg)
      }
    }

    viewModelScope.launch {
      val cached = playlistRepo.loadCachedChannels()
      if (cached.isNotEmpty()) {
        applyLoadedChannels(cached, sourceLabel = "Cached", isInitialFromCache = true)
      }
      triggerPlaylistRefresh(firebaseRepo.remoteConfig.value, force = true)
    }
  }

  fun onAppForegrounded() {
    isForeground = true
    firebaseRepo.startListening()
    firebaseRepo.refreshConfigNow()

    val state = _uiState.value
    playerController.setMaintenancePaused(state.isMaintenanceActive)
    if (!state.isMaintenanceActive && !state.showModeSelector && state.selectedMode != null) {
      playerController.resumeFromBackground(shouldAutoPlay = state.autoPlay)
    }

    val mode = state.selectedMode
    if (mode != null) {
      firebaseRepo.registerInstallAndVisit(mode)
      startHeartbeatLoop(mode)
    }
  }

  fun onAppBackgrounded() {
    isForeground = false
    heartbeatJob?.cancel()
    heartbeatJob = null
    playerController.pauseForBackground()
    firebaseRepo.clearOnlinePresence()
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
    firebaseRepo.registerInstallAndVisit(mode)
    if (isForeground) {
      startHeartbeatLoop(mode)
    }
    val state = _uiState.value
    evaluatePendingPopups(state.remoteConfig)

    if (!state.isMaintenanceActive) {
      val current = state.currentChannel
      if (current != null && state.autoPlay) {
        playerController.playChannel(current, autoPlay = true)
      } else if (state.channels.isEmpty()) {
        triggerPlaylistRefresh(state.remoteConfig, force = true)
      }
    }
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

  fun playChannel(channel: ChannelItem, autoPlay: Boolean = true) {
    val updatedRecents =
      (listOf(channel.normKey) + _uiState.value.recentKeys.filter { it != channel.normKey }).take(24)
    prefs.setRecentKeys(updatedRecents)
    prefs.setLastChannelUrl(channel.url)
    prefs.setLastChannelKey(channel.normKey)
    _uiState.update {
      it.copy(
        currentChannel = channel,
        recentKeys = updatedRecents,
      )
    }
    if (!_uiState.value.isMaintenanceActive) {
      playerController.playChannel(channel, autoPlay = autoPlay)
    } else {
      playerController.setMaintenancePaused(true)
    }
  }

  fun nextChannel(showFeedback: Boolean = true) {
    val list = getFilteredOrAllChannels()
    if (list.isEmpty()) return
    val current = _uiState.value.currentChannel
    val idx = list.indexOfFirst { it.id == current?.id }
    val next = list[(idx + 1).coerceAtLeast(0) % list.size]
    playChannel(next, autoPlay = true)
    if (showFeedback) showToast(next.name)
  }

  fun prevChannel(showFeedback: Boolean = true) {
    val list = getFilteredOrAllChannels()
    if (list.isEmpty()) return
    val current = _uiState.value.currentChannel
    val idx = list.indexOfFirst { it.id == current?.id }
    val prevIdx = if (idx <= 0) list.lastIndex else idx - 1
    val prev = list[prevIdx]
    playChannel(prev, autoPlay = true)
    if (showFeedback) showToast(prev.name)
  }

  fun togglePlayPause() {
    playerController.togglePlayPause()
  }

  fun refreshCurrentChannel() {
    if (_uiState.value.isMaintenanceActive) return
    val cur = _uiState.value.currentChannel ?: _uiState.value.channels.firstOrNull() ?: return
    playerController.playChannel(cur, autoPlay = true)
    showToast(
      if (_uiState.value.language == AppLanguage.BN) "রিফ্রেশ হচ্ছে: ${cur.name}"
      else "Refreshing: ${cur.name}",
    )
  }

  fun cycleAspectRatio(): AspectRatioOption {
    val next = _uiState.value.aspectRatio.next()
    prefs.setAspectRatioIndex(next.ordinal)
    playerController.setAspectRatio(next)
    _uiState.update { it.copy(aspectRatio = next) }
    showToast("Ratio: ${next.label}")
    return next
  }

  fun toggleFavorite(channel: ChannelItem) {
    val currentFavs = _uiState.value.favoriteKeys.toMutableSet()
    val added =
      if (currentFavs.contains(channel.normKey)) {
        currentFavs.remove(channel.normKey)
        false
      } else {
        currentFavs.add(channel.normKey)
        true
      }
    prefs.setFavoriteKeys(currentFavs.toList())
    val updatedCategories = buildCategories(_uiState.value.channels, currentFavs)
    _uiState.update { it.copy(favoriteKeys = currentFavs, categories = updatedCategories) }
    val msg =
      if (_uiState.value.language == AppLanguage.BN) {
        if (added) "পছন্দে যোগ করা হয়েছে" else "পছন্দ থেকে সরানো হয়েছে"
      } else {
        if (added) "Added to Favorites" else "Removed from Favorites"
      }
    showToast(msg)
  }

  fun setCategory(category: String) {
    _uiState.update { it.copy(activeCategory = category) }
  }

  fun setSearchQuery(query: String) {
    _uiState.update { it.copy(searchQuery = query) }
  }

  fun setLanguage(lang: AppLanguage) {
    prefs.setLanguage(lang)
    _uiState.update { it.copy(language = lang) }
  }

  fun setTheme(themeId: String) {
    prefs.setThemeId(themeId)
    _uiState.update { it.copy(themeId = themeId) }
  }

  fun setAutoPlay(enabled: Boolean) {
    prefs.setAutoPlayEnabled(enabled)
    _uiState.update { it.copy(autoPlay = enabled) }
  }

  fun setGridView(isGrid: Boolean) {
    prefs.setGridView(isGrid)
    _uiState.update { it.copy(isGridView = isGrid) }
  }

  fun refreshPlaylistNow() {
    triggerPlaylistRefresh(_uiState.value.remoteConfig, force = true)
    showToast(
      if (_uiState.value.language == AppLanguage.BN) "চ্যানেল আপডেট হচ্ছে..." else "Updating playlist...",
    )
  }

  fun applyCustomUrl(rawUrl: String) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingPlaylist = true, playlistError = null) }
      val result = playlistRepo.saveCustomUrlAndLoad(rawUrl)
      if (result != null) {
        _uiState.update {
          it.copy(
            customPlaylistUrl = prefs.getCustomPlaylistUrl().orEmpty(),
            customPlaylistFileName = "",
          )
        }
        applyLoadedChannels(result.channels, result.sourceLabel, isInitialFromCache = false, selectFirst = true)
        showToast(
          if (_uiState.value.language == AppLanguage.BN) "কাস্টম লিংক লোড হয়েছে (${result.channels.size})"
          else "Custom link loaded (${result.channels.size})",
        )
      } else {
        _uiState.update { it.copy(isLoadingPlaylist = false) }
        showToast(
          if (_uiState.value.language == AppLanguage.BN) "সঠিক M3U লিংক দিন বা নেটওয়ার্ক দেখুন"
          else "Invalid or unreachable M3U URL",
        )
      }
    }
  }

  fun applyCustomFileUri(uri: Uri) {
    viewModelScope.launch {
      val name = resolveDisplayName(uri)
      _uiState.update { it.copy(isLoadingPlaylist = true, playlistError = null) }
      val result = playlistRepo.saveCustomFileUriAndLoad(uri, name)
      if (result != null) {
        _uiState.update {
          it.copy(
            customPlaylistFileName = prefs.getCustomPlaylistFileName().orEmpty(),
            customPlaylistUrl = "",
          )
        }
        applyLoadedChannels(result.channels, result.sourceLabel, isInitialFromCache = false, selectFirst = true)
        showToast(
          if (_uiState.value.language == AppLanguage.BN) "ফাইল লোড হয়েছে (${result.channels.size})"
          else "Playlist file loaded (${result.channels.size})",
        )
      } else {
        _uiState.update { it.copy(isLoadingPlaylist = false) }
        showToast(
          if (_uiState.value.language == AppLanguage.BN) "ফাইলে কোনো বৈধ চ্যানেল পাওয়া যায়নি"
          else "No valid channels found in file",
        )
      }
    }
  }

  fun resetDefaultPlaylist() {
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isLoadingPlaylist = true,
          customPlaylistUrl = "",
          customPlaylistFileName = "",
          playlistError = null,
        )
      }
      val result = playlistRepo.resetToDefaultPlaylist(_uiState.value.remoteConfig)
      if (result != null) {
        applyLoadedChannels(result.channels, result.sourceLabel, isInitialFromCache = false, selectFirst = true)
        showToast(
          if (_uiState.value.language == AppLanguage.BN) "ডিফল্ট প্লেলিস্ট ফিরে এসেছে"
          else "Default playlist restored",
        )
      } else {
        _uiState.update { it.copy(isLoadingPlaylist = false, playlistError = "Playlist unavailable") }
      }
    }
  }

  fun clearAllUserData() {
    prefs.clearUserMediaData()
    _uiState.update {
      it.copy(
        favoriteKeys = emptySet(),
        recentKeys = emptyList(),
        customPlaylistUrl = "",
        customPlaylistFileName = "",
        activeCategory = "All",
        searchQuery = "",
        aspectRatio = AspectRatioOption.FIT,
      )
    }
    playerController.setAspectRatio(AspectRatioOption.FIT)
    resetDefaultPlaylist()
  }

  fun showToast(message: String) {
    toastJob?.cancel()
    _uiState.update { it.copy(toastMessage = message) }
    toastJob =
      viewModelScope.launch {
        delay(2_400L)
        _uiState.update { it.copy(toastMessage = null) }
      }
  }

  private fun getFilteredOrAllChannels(): List<ChannelItem> {
    val state = _uiState.value
    val base =
      when (state.activeCategory) {
        "All" -> state.channels
        "Favorites" -> state.channels.filter { state.favoriteKeys.contains(it.normKey) }
        else -> state.channels.filter { it.group.equals(state.activeCategory, ignoreCase = true) }
      }
    return base.ifEmpty { state.channels }
  }

  private fun handleRemoteConfigUpdate(cfg: RemoteConfig) {
    playerController.setMaintenancePaused(cfg.maintenance.enabled)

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

    val playlistSig = "${cfg.playlistMode}|${cfg.m3uUrl}|${cfg.directPlaylistText.hashCode()}|${cfg.playlistUpdatedAt}"
    if (playlistSig != lastPlaylistSignature) {
      lastPlaylistSignature = playlistSig
      triggerPlaylistRefresh(cfg, force = false)
    }
  }

  private fun triggerPlaylistRefresh(cfg: RemoteConfig, force: Boolean) {
    if (playlistRefreshJob?.isActive == true && !force) return
    playlistRefreshJob?.cancel()
    playlistRefreshJob =
      viewModelScope.launch {
        _uiState.update { it.copy(isLoadingPlaylist = it.channels.isEmpty(), playlistError = null) }
        val result = playlistRepo.refreshPlaylist(cfg)
        if (result != null) {
          applyLoadedChannels(result.channels, result.sourceLabel, isInitialFromCache = result.fromCache)
        } else if (_uiState.value.channels.isEmpty()) {
          _uiState.update {
            it.copy(
              isLoadingPlaylist = false,
              playlistError = "Could not load playlist. Check internet or M3U source.",
            )
          }
        } else {
          _uiState.update { it.copy(isLoadingPlaylist = false) }
        }
      }
  }

  private fun applyLoadedChannels(
    loaded: List<ChannelItem>,
    sourceLabel: String,
    isInitialFromCache: Boolean,
    selectFirst: Boolean = false,
  ) {
    val favs = _uiState.value.favoriteKeys
    val categories = buildCategories(loaded, favs)
    val prevCurrent = _uiState.value.currentChannel
    val savedUrl = prefs.getLastChannelUrl()
    val savedKey = prefs.getLastChannelKey()

    val chosen =
      when {
        selectFirst -> loaded.firstOrNull()
        prevCurrent != null ->
          loaded.firstOrNull { it.url == prevCurrent.url }
            ?: loaded.firstOrNull { it.normKey == prevCurrent.normKey }
            ?: loaded.firstOrNull()
        !savedUrl.isNullOrBlank() ->
          loaded.firstOrNull { it.url == savedUrl }
            ?: loaded.firstOrNull { it.normKey == savedKey }
            ?: loaded.firstOrNull()
        !savedKey.isNullOrBlank() ->
          loaded.firstOrNull { it.normKey == savedKey } ?: loaded.firstOrNull()
        else -> loaded.firstOrNull()
      }

    val shouldStartPlayback =
      chosen != null &&
        !_uiState.value.isMaintenanceActive &&
        !_uiState.value.showModeSelector &&
        _uiState.value.selectedMode != null &&
        (prevCurrent == null || prevCurrent.url != chosen.url || selectFirst)

    _uiState.update { state ->
      val validCategory =
        if (
          state.activeCategory == "All" ||
            state.activeCategory == "Favorites" ||
            categories.any { it.name.equals(state.activeCategory, ignoreCase = true) }
        ) {
          state.activeCategory
        } else {
          "All"
        }

      state.copy(
        channels = loaded,
        categories = categories,
        isLoadingPlaylist = if (isInitialFromCache) false else false,
        playlistSourceLabel = sourceLabel,
        playlistError = null,
        currentChannel = chosen ?: state.currentChannel,
        activeCategory = validCategory,
      )
    }

    if (chosen != null) {
      prefs.setLastChannelUrl(chosen.url)
      prefs.setLastChannelKey(chosen.normKey)
    }

    if (shouldStartPlayback && chosen != null) {
      playerController.playChannel(chosen, autoPlay = _uiState.value.autoPlay)
    }
  }

  private fun buildCategories(channels: List<ChannelItem>, favKeys: Set<String>): List<CategoryItem> {
    val counts = LinkedHashMap<String, Int>()
    channels.forEach { ch ->
      val g = ch.group.ifBlank { "General" }
      counts[g] = (counts[g] ?: 0) + 1
    }
    val list = ArrayList<CategoryItem>(counts.size + 2)
    list.add(CategoryItem("All", channels.size))
    val favCount = channels.count { favKeys.contains(it.normKey) }
    list.add(CategoryItem("Favorites", favCount))
    counts.entries.forEach { (name, count) ->
      list.add(CategoryItem(name, count))
    }
    return list
  }

  private fun evaluatePendingPopups(cfg: RemoteConfig) {
    val state = _uiState.value
    if (state.showModeSelector || state.selectedMode == null || cfg.maintenance.enabled) return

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
            delay(1_000L)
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
            delay(1_000L)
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
          firebaseRepo.sendOnlineHeartbeat(mode)
          delay(30_000L)
        }
      }
  }

  private fun registerNetworkMonitor() {
    runCatching {
      val req =
        NetworkRequest.Builder()
          .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
          .build()
      connectivityManager?.registerNetworkCallback(req, networkCallback)
    }
  }

  private fun checkNetworkOnline(ctx: Context): Boolean {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
    val net = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(net) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
  }

  private fun resolveDisplayName(uri: Uri): String {
    runCatching {
      getApplication<Application>().contentResolver.query(uri, null, null, null, null)?.use { c ->
        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && c.moveToFirst()) {
          return c.getString(idx)
        }
      }
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "custom.m3u"
  }

  override fun onCleared() {
    super.onCleared()
    heartbeatJob?.cancel()
    noticeTimerJob?.cancel()
    adTimerJob?.cancel()
    toastJob?.cancel()
    playlistRefreshJob?.cancel()
    runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
    firebaseRepo.stopListening()
    playerController.release()
  }
}
