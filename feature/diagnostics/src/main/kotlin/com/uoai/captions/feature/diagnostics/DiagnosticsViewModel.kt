package com.uoai.captions.feature.diagnostics

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.uoai.captions.core.media.CacheManager
import com.uoai.captions.core.model.ProviderPreflightSnapshot
import com.uoai.captions.core.model.RegistrationOutcome
import com.uoai.captions.core.uoai.AsrDataSource
import com.uoai.captions.core.uoai.CentralErrorMapper
import com.uoai.captions.core.uoai.ProviderPreflightChecker
import com.uoai.captions.core.uoai.UoaiControlClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DiagnosticsUiState(
    val isLoading: Boolean = true,
    val isMutatingModel: Boolean = false,
    val snapshot: ProviderPreflightSnapshot? = null,
    val cacheBytes: Long = 0L,
    val statusMessage: String? = null,
)

@HiltViewModel
class DiagnosticsViewModel @Inject constructor(
    private val preflightChecker: ProviderPreflightChecker,
    private val controlClient: UoaiControlClient,
    private val asrDataSource: AsrDataSource,
    private val cacheManager: CacheManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DiagnosticsUiState())
    val uiState: StateFlow<DiagnosticsUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val snap = preflightChecker.runPreflight()
            val cacheBytes = cacheManager.calculateTemporaryCacheBytes()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    snapshot = snap,
                    cacheBytes = cacheBytes,
                )
            }
        }
    }

    fun buildRegistrationIntent(): Result<Intent> = runCatching {
        controlClient.buildRegistrationIntent()
    }

    fun buildOpenProviderIntent(): Intent? = controlClient.buildOpenProviderIntent()

    fun onRegistrationResult(resultCode: Int, data: Intent?) {
        when (val outcome = controlClient.handleRegistrationResult(resultCode, data)) {
            is RegistrationOutcome.Approved -> {
                _uiState.update { it.copy(statusMessage = "Credential rotated securely in Android Keystore.") }
                refresh()
            }
            is RegistrationOutcome.Denied -> {
                _uiState.update { it.copy(statusMessage = "Registration ${outcome.code}: ${outcome.message}") }
                refresh()
            }
        }
    }

    fun disconnectAndClearCredentials() {
        controlClient.clearCredentials()
        _uiState.update { it.copy(statusMessage = "Cleared cached Keystore credential.") }
        refresh()
    }

    fun loadAsrModel(profileOrModelId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingModel = true, statusMessage = null) }
            val msg = runCatching {
                val res = asrDataSource.loadAudioModel(profileOrModelId)
                if (res.success) "Loaded ASR model '${res.modelId ?: profileOrModelId}' (${res.loadTimeMs} ms)."
                else "ASR model load returned state=${res.state}."
            }.getOrElse { err -> CentralErrorMapper.map(err).message }
            _uiState.update { it.copy(isMutatingModel = false, statusMessage = msg) }
            refresh()
        }
    }

    fun unloadAsrModels() {
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingModel = true, statusMessage = null) }
            val msg = runCatching {
                val res = asrDataSource.unloadAudioModel(force = false)
                if (res.success) "Unloaded local Whisper/Cactus ASR models from RAM."
                else "Unload returned state=${res.state}."
            }.getOrElse { err -> CentralErrorMapper.map(err).message }
            _uiState.update { it.copy(isMutatingModel = false, statusMessage = msg) }
            refresh()
        }
    }

    fun clearTemporaryCache() {
        viewModelScope.launch {
            val freed = cacheManager.clearAllTemporaryCache()
            val remaining = cacheManager.calculateTemporaryCacheBytes()
            _uiState.update {
                it.copy(
                    cacheBytes = remaining,
                    statusMessage = "Cleared ${freed / 1024L} KB of temporary processing cache.",
                )
            }
        }
    }
}
