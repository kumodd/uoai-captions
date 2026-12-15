package com.uoai.captions.feature.processing

import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.uoai.captions.core.database.ProjectRepository
import com.uoai.captions.core.media.CacheManager
import com.uoai.captions.core.model.JobStage
import com.uoai.captions.core.model.ProcessingProgress
import com.uoai.captions.core.model.RegistrationOutcome
import com.uoai.captions.core.uoai.UoaiControlClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProcessingUiState(
    val projectId: String = "",
    val fileName: String = "",
    val progress: ProcessingProgress? = null,
    val shouldNavigateToEditor: Boolean = false,
    val shouldNavigateBackToPreflight: Boolean = false,
)

@HiltViewModel
class ProcessingViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val orchestrator: CaptionPipelineOrchestrator,
    private val projectRepository: ProjectRepository,
    private val controlClient: UoaiControlClient,
    private val cacheManager: CacheManager,
) : ViewModel() {

    private val projectId: String = checkNotNull(savedStateHandle["projectId"])
    private val navigated = MutableStateFlow(false)

    val uiState: StateFlow<ProcessingUiState> = combine(
        projectRepository.observeProject(projectId),
        orchestrator.progress,
        navigated,
    ) { project, prog, alreadyNavigated ->
        val relevant = prog?.takeIf { it.projectId == projectId }
        val ready = !alreadyNavigated && (relevant?.stage == JobStage.READY_FOR_EDITING || project?.jobStage == JobStage.READY_FOR_EDITING)
        val cancelled = !alreadyNavigated && relevant?.stage == JobStage.CANCELLED
        ProcessingUiState(
            projectId = projectId,
            fileName = project?.fileName.orEmpty(),
            progress = relevant,
            shouldNavigateToEditor = ready,
            shouldNavigateBackToPreflight = cancelled,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ProcessingUiState(projectId = projectId),
    )

    fun startIfNeeded(onServiceNotification: (Boolean, String, String) -> Unit) {
        orchestrator.startOrResumePipeline(
            projectId = projectId,
            onForegroundStateChanged = onServiceNotification,
        )
    }

    fun retry(onServiceNotification: (Boolean, String, String) -> Unit) {
        orchestrator.startOrResumePipeline(
            projectId = projectId,
            onForegroundStateChanged = onServiceNotification,
        )
    }

    fun clearCacheAndRetry(onServiceNotification: (Boolean, String, String) -> Unit) {
        viewModelScope.launch {
            cacheManager.clearAllTemporaryCache()
            orchestrator.startOrResumePipeline(
                projectId = projectId,
                onForegroundStateChanged = onServiceNotification,
            )
        }
    }

    fun buildRegistrationIntent(): Result<Intent> = runCatching {
        controlClient.buildRegistrationIntent()
    }

    fun onRegistrationResult(
        resultCode: Int,
        data: Intent?,
        onServiceNotification: (Boolean, String, String) -> Unit,
    ) {
        when (controlClient.handleRegistrationResult(resultCode, data)) {
            is RegistrationOutcome.Approved -> retry(onServiceNotification)
            is RegistrationOutcome.Denied -> Unit
        }
    }

    fun cancelProcessing() {
        orchestrator.cancelActiveJob()
    }

    fun confirmExternalAudioAndContinue(onServiceNotification: (Boolean, String, String) -> Unit) {
        viewModelScope.launch {
            val current = projectRepository.getProject(projectId) ?: return@launch
            projectRepository.upsertProject(current.copy(externalAudioConsent = true))
            orchestrator.startOrResumePipeline(
                projectId = projectId,
                onForegroundStateChanged = onServiceNotification,
            )
        }
    }

    fun buildOpenProviderIntent(): Intent? = controlClient.buildOpenProviderIntent()

    fun markNavigationHandled() {
        navigated.value = true
        orchestrator.clearProgress()
    }
}
