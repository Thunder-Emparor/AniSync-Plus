package com.anisync.android.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anisync.android.domain.Result
import com.anisync.android.simkl.SimklAccountProfile
import com.anisync.android.simkl.SimklOptionsConfig
import com.anisync.android.simkl.SimklRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * ViewModel powering the Simkl account & sync options page inside Tracking Settings.
 */
@HiltViewModel
class SimklSettingsViewModel @Inject constructor(
    val simklRepository: SimklRepository,
) : ViewModel() {

    val profile: StateFlow<SimklAccountProfile?> = simklRepository.profile
    val options: StateFlow<SimklOptionsConfig> = simklRepository.options
    val accessToken: StateFlow<String> = simklRepository.accessToken
    val customClientId: StateFlow<String> = simklRepository.customClientId
    val customClientSecret: StateFlow<String> = simklRepository.customClientSecret
    val isSyncingLists: StateFlow<Boolean> = simklRepository.isSyncingLists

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
                is Result.Success -> {
                    _statusMessage.value = "Signed in to Simkl as ${res.data.name}"
                }
                is Result.Error -> {
                    _statusMessage.value = res.message
                }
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

    fun clearMessage() {
        _statusMessage.value = null
    }
}
