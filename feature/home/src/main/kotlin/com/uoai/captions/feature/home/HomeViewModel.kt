package com.uoai.captions.feature.home

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.uoai.captions.core.database.ProjectRepository
import com.uoai.captions.core.media.CacheManager
import com.uoai.captions.core.model.AppError
import com.uoai.captions.core.model.CaptionProject
import com.uoai.captions.core.model.ProviderPreflightSnapshot
import com.uoai.captions.core.model.RegistrationOutcome
import com.uoai.captions.core.uoai.CentralErrorMapper
import com.uoai.captions.core.uoai.ProviderPreflightChecker
import com.uoai.captions.core.uoai.UoaiControlClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val isCheckingProvider: Boolean = true,
    val preflight: ProviderPreflightSnapshot? = null,
    val registrationError: AppError? = null,
    val recentProjects: List<CaptionProject> = emptyList(),
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val preflightChecker: ProviderPreflightChecker,
    private val controlClient: UoaiControlClient,
    private val projectRepository: ProjectRepository,
    private val cacheManager: CacheManager,
) : ViewModel() {

    private val checking = MutableStateFlow(true)
    private val preflightState = MutableStateFlow<ProviderPreflightSnapshot?>(null)
    private val regError = MutableStateFlow<AppError?>(null)

    val uiState: StateFlow<HomeUiState> = combine(
        checking,
        preflightState,
        regError,
        projectRepository.observeRecentProjects(),
    ) { isChecking, snapshot, err, projects ->
        HomeUiState(
            isCheckingProvider = isChecking,
            preflight = snapshot,
            registrationError = err,
            recentProjects = projects,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState(),
    )

    init {
        refreshProviderStatus()
    }

    fun refreshProviderStatus() {
        viewModelScope.launch {
            checking.value = true
            regError.value = null
            preflightState.value = preflightChecker.runPreflight()
            checking.value = false
        }
    }

    fun buildRegistrationIntent(): Result<Intent> = runCatching {
        controlClient.buildRegistrationIntent()
    }.onFailure { err ->
        regError.value = CentralErrorMapper.map(err)
    }

    fun buildOpenProviderIntent(): Intent? = controlClient.buildOpenProviderIntent()

    fun onRegistrationResult(resultCode: Int, data: Intent?) {
        when (val outcome = controlClient.handleRegistrationResult(resultCode, data)) {
            is RegistrationOutcome.Approved -> {
                regError.value = null
                refreshProviderStatus()
            }
            is RegistrationOutcome.Denied -> {
                regError.value = AppError.RegistrationFailed(outcome.code, outcome.message)
                refreshProviderStatus()
            }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            projectRepository.deleteProject(projectId)
            cacheManager.deleteProjectAssets(projectId)
        }
    }
}
