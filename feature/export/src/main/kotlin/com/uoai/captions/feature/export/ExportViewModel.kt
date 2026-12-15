package com.uoai.captions.feature.export

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.uoai.captions.core.database.ProjectRepository
import com.uoai.captions.core.media.CacheManager
import com.uoai.captions.core.media.Media3ExportEngine
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.CaptionProject
import com.uoai.captions.core.model.CaptionStyle
import com.uoai.captions.core.model.ExportFormat
import com.uoai.captions.core.model.ExportProgress
import com.uoai.captions.core.model.ExportResolutionMode
import com.uoai.captions.core.model.MediaMetadataInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ExportUiState(
    val project: CaptionProject? = null,
    val cues: List<CaptionCue> = emptyList(),
    val style: CaptionStyle = CaptionStyle(),
    val selectedFormat: ExportFormat = ExportFormat.BURNED_IN_MP4,
    val selectedResolutionMode: ExportResolutionMode = ExportResolutionMode.ORIGINAL,
    val availableStorageBytes: Long = 0L,
    val requiredStorageBytes: Long = MediaMetadataInfo.MIN_WORKING_STORAGE_BYTES,
    val suggestedFileName: String = "video_captioned.mp4",
    val progress: ExportProgress = ExportProgress(),
    val shareSubtitleUri: Uri? = null,
    val subtitleMessage: String? = null,
) {
    val hasSufficientStorage: Boolean get() = availableStorageBytes >= requiredStorageBytes
}

@HiltViewModel
class ExportViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val projectRepository: ProjectRepository,
    private val exportEngine: Media3ExportEngine,
    private val exportOrchestrator: ExportOrchestrator,
    private val cacheManager: CacheManager,
) : ViewModel() {

    private val projectId: String = checkNotNull(savedStateHandle["projectId"])
    private val localState = MutableStateFlow(LocalExportState())

    private data class LocalExportState(
        val selectedFormat: ExportFormat = ExportFormat.BURNED_IN_MP4,
        val selectedResolutionMode: ExportResolutionMode = ExportResolutionMode.ORIGINAL,
        val availableStorageBytes: Long = 0L,
        val shareSubtitleUri: Uri? = null,
        val subtitleMessage: String? = null,
    )

    val uiState: StateFlow<ExportUiState> = combine(
        projectRepository.observeProject(projectId),
        projectRepository.observeCues(projectId),
        projectRepository.observeStyle(projectId),
        localState,
        exportOrchestrator.state,
    ) { project, cues, style, local, activeExport ->
        val fileName = project?.let {
            when (local.selectedFormat) {
                ExportFormat.BURNED_IN_MP4 -> exportEngine.buildCaptionedMp4FileName(it.fileName, it.targetLanguageCode)
                ExportFormat.SRT, ExportFormat.VTT -> exportEngine.buildSubtitleFileName(it.fileName, local.selectedFormat, it.targetLanguageCode)
            }
        } ?: "video_captioned.mp4"
        val reqBytes = project?.let { MediaMetadataInfo.computeRequiredStorageBytes(it.fileSizeBytes) }
            ?: MediaMetadataInfo.MIN_WORKING_STORAGE_BYTES
        val relevantProgress = if (activeExport.projectId == projectId) {
            activeExport.progress
        } else {
            ExportProgress(format = local.selectedFormat)
        }
        ExportUiState(
            project = project,
            cues = cues,
            style = style,
            selectedFormat = local.selectedFormat,
            selectedResolutionMode = local.selectedResolutionMode,
            availableStorageBytes = local.availableStorageBytes,
            requiredStorageBytes = reqBytes,
            suggestedFileName = fileName,
            progress = relevantProgress,
            shareSubtitleUri = local.shareSubtitleUri,
            subtitleMessage = local.subtitleMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ExportUiState(),
    )

    init {
        refreshStorage()
    }

    fun refreshStorage() {
        localState.update { it.copy(availableStorageBytes = cacheManager.availableStorageBytes()) }
    }

    fun selectFormat(format: ExportFormat) {
        if (uiState.value.progress.isRunning) return
        exportOrchestrator.resetStateForFormat(projectId, format)
        localState.update {
            it.copy(
                selectedFormat = format,
                subtitleMessage = null,
            )
        }
    }

    fun selectResolutionMode(mode: ExportResolutionMode) {
        if (uiState.value.progress.isRunning) return
        localState.update { it.copy(selectedResolutionMode = mode) }
    }

    fun startMp4Export(
        resolutionMode: ExportResolutionMode = uiState.value.selectedResolutionMode,
        onServiceStateChanged: (Boolean, String, String) -> Unit = { _, _, _ -> },
    ) {
        val state = uiState.value
        val project = state.project ?: return
        localState.update { it.copy(subtitleMessage = null, selectedResolutionMode = resolutionMode) }
        exportOrchestrator.startMp4Export(
            project = project,
            cues = state.cues,
            style = state.style,
            resolutionMode = resolutionMode,
            onServiceStateChanged = onServiceStateChanged,
        )
    }

    fun cancelExport() {
        exportOrchestrator.cancelActiveExport()
    }

    fun exportSubtitleToSafUri(uri: Uri) {
        val state = uiState.value
        val project = state.project ?: return
        viewModelScope.launch {
            val res = exportEngine.exportSubtitleToSafUri(
                targetUri = uri,
                cues = state.cues,
                format = state.selectedFormat,
                videoDurationMs = project.durationMs,
            )
            localState.update {
                it.copy(
                    subtitleMessage = res.fold(
                        onSuccess = { "Saved ${state.suggestedFileName} (UTF-8) successfully." },
                        onFailure = { err -> "Failed to save subtitle file: ${err.message}" },
                    ),
                )
            }
        }
    }

    fun prepareShareSubtitle() {
        val state = uiState.value
        val project = state.project ?: return
        viewModelScope.launch {
            val res = exportEngine.createShareableSubtitleUri(
                originalFileName = project.fileName,
                cues = state.cues,
                format = state.selectedFormat,
                videoDurationMs = project.durationMs,
                languageSuffix = project.targetLanguageCode,
            )
            res.onSuccess { uri ->
                localState.update { it.copy(shareSubtitleUri = uri) }
            }.onFailure { err ->
                localState.update { it.copy(subtitleMessage = "Unable to prepare subtitle share: ${err.message}") }
            }
        }
    }

    fun consumeShareSubtitleUri() {
        localState.update { it.copy(shareSubtitleUri = null) }
    }
}
