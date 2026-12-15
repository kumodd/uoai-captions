package com.uoai.captions.feature.preflight

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.uoai.captions.core.database.ProjectRepository
import com.uoai.captions.core.media.MediaInspectionResult
import com.uoai.captions.core.media.MediaPreflightInspector
import com.uoai.captions.core.model.AppError
import com.uoai.captions.core.model.CaptionProject
import com.uoai.captions.core.model.JobStage
import com.uoai.captions.core.model.MediaMetadataInfo
import com.uoai.captions.core.model.ProviderPreflightSnapshot
import com.uoai.captions.core.model.ProviderReadinessStatus
import com.uoai.captions.core.model.RegistrationOutcome
import com.uoai.captions.core.model.TranslationMode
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
import java.util.UUID
import javax.inject.Inject

data class PreflightUiState(
    val isLoading: Boolean = true,
    val isLoadingModel: Boolean = false,
    val projectId: String = UUID.randomUUID().toString(),
    val metadata: MediaMetadataInfo? = null,
    val mediaError: AppError? = null,
    val registrationError: AppError? = null,
    val providerSnapshot: ProviderPreflightSnapshot? = null,
    val selectedProviderId: String = "auto",
    val selectedModelId: String = "auto",
    val selectedLanguage: String = "auto",
    val selectedScript: String = "canonical",
    val llmRefinementEnabled: Boolean = true,
    val selectedTargetLanguageCode: String? = null,
    val selectedTranslationMode: TranslationMode = TranslationMode.REPLACE,
    val showExternalAudioConsentDialog: Boolean = false,
    val activeExternalProviderName: String = "",
    val modelActionMessage: String? = null,
    val createdProjectIdForNavigation: String? = null,
) {
    val canGenerate: Boolean
        get() = !isLoading &&
            !isLoadingModel &&
            metadata != null &&
            mediaError == null &&
            metadata.hasSufficientStorage &&
            providerSnapshot?.canRunTranscription == true

    val disabledReason: String?
        get() = when {
            isLoading -> "Inspecting video & provider readiness..."
            mediaError != null -> mediaError.title
            metadata != null && !metadata.hasSufficientStorage -> "Insufficient device storage for extraction"
            providerSnapshot?.readinessStatus == ProviderReadinessStatus.REGISTRATION_REQUIRED ->
                "Connect Local AI above to authorize transcription"
            providerSnapshot?.canRunTranscription != true ->
                "Start UOAI and load an audio model above to continue"
            else -> null
        }
}

@HiltViewModel
class PreflightViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val mediaInspector: MediaPreflightInspector,
    private val preflightChecker: ProviderPreflightChecker,
    private val projectRepository: ProjectRepository,
    private val controlClient: UoaiControlClient,
    private val asrDataSource: AsrDataSource,
) : ViewModel() {

    private val sourceUri: String = Uri.decode(checkNotNull(savedStateHandle["encodedUri"]))
    private val _uiState = MutableStateFlow(PreflightUiState())
    val uiState: StateFlow<PreflightUiState> = _uiState.asStateFlow()

    init {
        loadPreflight()
    }

    fun loadPreflight() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, mediaError = null, registrationError = null) }
            val projectId = _uiState.value.projectId
            val inspection = mediaInspector.inspect(sourceUri, projectId)
            val snapshot = preflightChecker.runPreflight()

            when (inspection) {
                is MediaInspectionResult.Invalid -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            mediaError = inspection.error,
                            providerSnapshot = snapshot,
                        )
                    }
                }
                is MediaInspectionResult.Valid -> {
                    val meta = inspection.metadata
                    val storageErr = if (!meta.hasSufficientStorage) {
                        AppError.InsufficientStorage(
                            requiredMb = meta.requiredStorageBytes / (1024L * 1024L),
                            availableMb = meta.availableStorageBytes / (1024L * 1024L),
                        )
                    } else {
                        null
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            metadata = meta,
                            mediaError = storageErr,
                            providerSnapshot = snapshot,
                            llmRefinementEnabled = snapshot.isLlmReady,
                        )
                    }
                }
            }
        }
    }

    fun refreshProviderOnly() {
        viewModelScope.launch {
            val snapshot = preflightChecker.runPreflight()
            _uiState.update {
                it.copy(
                    providerSnapshot = snapshot,
                    llmRefinementEnabled = if (it.providerSnapshot == null) snapshot.isLlmReady else it.llmRefinementEnabled && snapshot.isLlmReady,
                )
            }
        }
    }

    fun buildRegistrationIntent(): Result<Intent> = runCatching {
        controlClient.buildRegistrationIntent()
    }.onFailure { err ->
        _uiState.update { it.copy(registrationError = CentralErrorMapper.map(err)) }
    }

    fun onRegistrationResult(resultCode: Int, data: Intent?) {
        when (val outcome = controlClient.handleRegistrationResult(resultCode, data)) {
            is RegistrationOutcome.Approved -> {
                _uiState.update { it.copy(registrationError = null) }
                refreshProviderOnly()
            }
            is RegistrationOutcome.Denied -> {
                _uiState.update {
                    it.copy(registrationError = AppError.RegistrationFailed(outcome.code, outcome.message))
                }
            }
        }
    }

    fun selectProvider(providerId: String, defaultModelId: String = "auto") {
        // Clamp language to provider-supported subset when switching to Cactus Hinglish
        val nextLanguage = if (providerId == "cactus" && _uiState.value.selectedLanguage !in setOf("auto", "en", "en,hi", "hi")) {
            "en,hi"
        } else {
            _uiState.value.selectedLanguage
        }
        _uiState.update {
            it.copy(
                selectedProviderId = providerId,
                selectedModelId = defaultModelId,
                selectedLanguage = nextLanguage,
            )
        }
    }

    fun selectModel(modelId: String) {
        _uiState.update { it.copy(selectedModelId = modelId) }
    }

    fun preloadSelectedAsrModel(profileOrModelId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingModel = true, modelActionMessage = null) }
            val msg = runCatching {
                val res = asrDataSource.loadAudioModel(profileOrModelId)
                if (res.success) "Loaded '${res.modelId ?: profileOrModelId}' into RAM."
                else "Model load returned state=${res.state}."
            }.getOrElse { err -> CentralErrorMapper.map(err).message }
            _uiState.update { it.copy(isLoadingModel = false, modelActionMessage = msg) }
            refreshProviderOnly()
        }
    }

    fun selectLanguage(languageCode: String) {
        _uiState.update { it.copy(selectedLanguage = languageCode) }
    }

    fun selectScript(script: String) {
        _uiState.update { it.copy(selectedScript = script) }
    }

    fun toggleLlmRefinement(enabled: Boolean) {
        _uiState.update { it.copy(llmRefinementEnabled = enabled) }
    }

    fun selectTargetLanguage(code: String?) {
        _uiState.update { it.copy(selectedTargetLanguageCode = code) }
    }

    fun selectTranslationMode(mode: TranslationMode) {
        _uiState.update { it.copy(selectedTranslationMode = mode) }
    }

    fun onGenerateClicked() {
        val state = _uiState.value
        val snapshot = state.providerSnapshot ?: return
        val isExternal = snapshot.isProviderExternal(state.selectedProviderId)
        if (isExternal) {
            val providerName = snapshot.audioProviders.firstOrNull { it.id == state.selectedProviderId }?.name
                ?: snapshot.activeAudioProviderName
                ?: state.selectedProviderId
            _uiState.update {
                it.copy(
                    showExternalAudioConsentDialog = true,
                    activeExternalProviderName = providerName,
                )
            }
        } else {
            createProjectAndStart(externalConsent = false)
        }
    }

    fun dismissExternalConsentDialog() {
        _uiState.update { it.copy(showExternalAudioConsentDialog = false) }
    }

    fun confirmExternalConsentAndStart() {
        _uiState.update { it.copy(showExternalAudioConsentDialog = false) }
        createProjectAndStart(externalConsent = true)
    }

    fun buildOpenProviderIntent(): Intent? = controlClient.buildOpenProviderIntent()

    fun consumeNavigation() {
        _uiState.update { it.copy(createdProjectIdForNavigation = null) }
    }

    private fun createProjectAndStart(externalConsent: Boolean) {
        val state = _uiState.value
        val meta = state.metadata ?: return
        viewModelScope.launch {
            val project = CaptionProject(
                projectId = state.projectId,
                sourceUri = meta.sourceUri,
                fileName = meta.fileName,
                fileSizeBytes = meta.fileSizeBytes,
                durationMs = meta.durationMs,
                widthPx = meta.widthPx,
                heightPx = meta.heightPx,
                rotationDegrees = meta.rotationDegrees,
                fps = meta.fps,
                containerMimeType = meta.containerMimeType,
                videoCodec = meta.videoCodec,
                audioCodec = meta.audioCodec,
                thumbnailPath = meta.thumbnailPath,
                jobStage = JobStage.IDLE,
                asrProviderId = state.selectedProviderId,
                asrModelId = state.selectedModelId,
                language = state.selectedLanguage,
                script = state.selectedScript,
                llmRefinementEnabled = state.llmRefinementEnabled,
                llmModelId = state.providerSnapshot?.activeLlmModel?.id ?: "auto",
                targetLanguageCode = if (state.providerSnapshot?.isLlmReady == true) state.selectedTargetLanguageCode else null,
                translationMode = state.selectedTranslationMode,
                externalAudioConsent = externalConsent,
            )
            projectRepository.upsertProject(project)
            _uiState.update { it.copy(createdProjectIdForNavigation = project.projectId) }
        }
    }
}
