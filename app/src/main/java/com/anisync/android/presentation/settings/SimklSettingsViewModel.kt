package com.anisync.android.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anisync.android.domain.Result
import com.anisync.android.extension.TrackerProvider
import com.anisync.android.simkl.SimklAccountProfile
import com.anisync.android.simkl.SimklOptionsConfig
import com.anisync.android.simkl.SimklRepository
import com.anisync.android.tracker.TrackerAccountProfile
import com.anisync.android.tracker.TrackerHubRepository
import com.anisync.android.tracker.TrackerServiceOptions
import com.anisync.android.tracker.TrackerUserEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * ViewModel powering the unified 6-provider account & sync options page inside Tracking Settings.
 */
@HiltViewModel
class SimklSettingsViewModel @Inject constructor(
    val simklRepository: SimklRepository,
    val trackerHubRepository: TrackerHubRepository,
) : ViewModel() {

    val profile: StateFlow<SimklAccountProfile?> = simklRepository.profile
    val options: StateFlow<SimklOptionsConfig> = simklRepository.options
    val accessToken: StateFlow<String> = simklRepository.accessToken
    val customClientId: StateFlow<String> = simklRepository.customClientId
    val customClientSecret: StateFlow<String> = simklRepository.customClientSecret
    val isSyncingLists: StateFlow<Boolean> = simklRepository.isSyncingLists

    val trackerProfiles: StateFlow<Map<TrackerProvider, TrackerAccountProfile?>> = trackerHubRepository.profilesMap
    val trackerLibraries: StateFlow<Map<TrackerProvider, List<TrackerUserEntry>>> = trackerHubRepository.librariesMap
    val trackerOptions: StateFlow<Map<TrackerProvider, TrackerServiceOptions>> = trackerHubRepository.optionsMap
    val syncingTrackers: StateFlow<Set<TrackerProvider>> = trackerHubRepository.syncingProviders

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    fun saveCredentials(clientId: String, clientSecret: String) {
        simklRepository.saveCustomCredentials(clientId, clientSecret)
        _statusMessage.value = if (clientId.isBlank()) {
            "Cleared custom Simkl credentials"
        } else {
            "Saved Simkl Client credentials"
        }
    }

    fun signInWithToken(token: String) {
        viewModelScope.launch {
            _isBusy.value = true
            when (val res = simklRepository.signInWithAccessToken(token)) {
                is Result.Success -> _statusMessage.value = "Signed in to Simkl as ${res.data.name}"
                is Result.Error -> _statusMessage.value = res.message
            }
            _isBusy.value = false
        }
    }

    fun refreshProfileAndLists() {
        viewModelScope.launch {
            _isBusy.value = true
            val info = simklRepository.fetchUserInfo()
            val sync = simklRepository.refreshAllLists()
            _statusMessage.value = when {
                info is Result.Error -> info.message
                sync is Result.Error -> sync.message
                else -> "Simkl watchlists synced"
            }
            _isBusy.value = false
        }
    }

    fun logout() {
        simklRepository.logout()
        _statusMessage.value = "Signed out from Simkl"
    }

    fun clearLocalCache() {
        simklRepository.clearLocalCache()
        _statusMessage.value = "Cleared cached Simkl watchlists"
    }

    fun updateOptions(transform: (SimklOptionsConfig) -> SimklOptionsConfig) {
        simklRepository.updateOptions(transform)
    }

    fun loginKitsu(username: String, password: String) {
        viewModelScope.launch {
            _isBusy.value = true
            when (val res = trackerHubRepository.loginKitsu(username, password)) {
                is Result.Success -> _statusMessage.value = "Signed in to Kitsu as ${res.data.name}"
                is Result.Error -> _statusMessage.value = res.message
            }
            _isBusy.value = false
        }
    }

    fun refreshTracker(provider: TrackerProvider) {
        if (provider == TrackerProvider.SIMKL) {
            refreshProfileAndLists()
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            when (val res = trackerHubRepository.refreshProfileAndLibrary(provider)) {
                is Result.Success -> _statusMessage.value = "${provider.label} library synced"
                is Result.Error -> _statusMessage.value = res.message
            }
            _isBusy.value = false
        }
    }

    fun logoutTracker(provider: TrackerProvider) {
        if (provider == TrackerProvider.SIMKL) {
            logout()
            return
        }
        trackerHubRepository.logout(provider)
        _statusMessage.value = "Signed out from ${provider.label}"
    }

    fun clearTrackerCache(provider: TrackerProvider) {
        trackerHubRepository.clearLocalCache(provider)
        _statusMessage.value = "Cleared cached ${provider.label} library"
    }

    fun updateTrackerOptions(provider: TrackerProvider, transform: (TrackerServiceOptions) -> TrackerServiceOptions) {
        trackerHubRepository.updateOptions(provider, transform)
    }

    fun clearMessage() {
        _statusMessage.value = null
    }
}
