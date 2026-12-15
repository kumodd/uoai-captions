package com.uoai.captions.feature.export

import com.uoai.captions.core.database.ProjectRepository
import com.uoai.captions.core.media.Media3ExportEngine
import com.uoai.captions.core.media.VideoExportOutcome
import com.uoai.captions.core.model.AppError
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.CaptionProject
import com.uoai.captions.core.model.CaptionStyle
import com.uoai.captions.core.model.ExportFormat
import com.uoai.captions.core.model.ExportProgress
import com.uoai.captions.core.model.ExportResolutionMode
import com.uoai.captions.core.model.JobStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class ActiveExportState(
    val projectId: String = "",
    val progress: ExportProgress = ExportProgress(),
)

/**
 * App-scoped MP4 export orchestrator preventing ViewModel cancellation on back navigation or rotation.
 */
@Singleton
class ExportOrchestrator @Inject constructor(
    private val projectRepository: ProjectRepository,
    private val exportEngine: Media3ExportEngine,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(ActiveExportState())
    val state: StateFlow<ActiveExportState> = _state.asStateFlow()

    private var activeExportJob: Job? = null

    fun startMp4Export(
        project: CaptionProject,
        cues: List<CaptionCue>,
        style: CaptionStyle,
        resolutionMode: ExportResolutionMode = ExportResolutionMode.ORIGINAL,
        onServiceStateChanged: (Boolean, String, String) -> Unit = { _, _, _ -> },
    ) {
        if (activeExportJob?.isActive == true && _state.value.projectId == project.projectId) return
        activeExportJob?.cancel()
        val outName = exportEngine.buildCaptionedMp4FileName(project.fileName)

        activeExportJob = scope.launch {
            projectRepository.updateJobStage(project.projectId, JobStage.EXPORTING_VIDEO)
            _state.value = ActiveExportState(
                projectId = project.projectId,
                progress = ExportProgress(
                    isRunning = true,
                    fraction = null,
                    outputFileName = outName,
                    format = ExportFormat.BURNED_IN_MP4,
                    resolutionMode = resolutionMode,
                ),
            )
            onServiceStateChanged(true, "Exporting Captioned Video", outName)

            val outcome = try {
                exportEngine.exportBurnedInMp4(
                    project = project,
                    cues = cues,
                    style = style,
                    resolutionMode = resolutionMode,
                    onProgress = { frac ->
                        val cur = _state.value
                        _state.value = cur.copy(progress = cur.progress.copy(fraction = frac))
                        val pctText = frac?.let { "${(it * 100).toInt()}% — $outName" } ?: outName
                        onServiceStateChanged(true, "Exporting Captioned Video", pctText)
                    },
                )
            } finally {
                onServiceStateChanged(false, "", "")
            }

            when (outcome) {
                is VideoExportOutcome.Success -> {
                    projectRepository.updateExportResult(
                        project.projectId,
                        outcome.mediaStoreUri.toString(),
                        JobStage.EXPORT_COMPLETED,
                    )
                    _state.value = ActiveExportState(
                        projectId = project.projectId,
                        progress = ExportProgress(
                            isRunning = false,
                            fraction = 1f,
                            outputFileName = outcome.fileName,
                            outputUri = outcome.mediaStoreUri.toString(),
                            format = ExportFormat.BURNED_IN_MP4,
                            resolutionMode = resolutionMode,
                            completed = true,
                        ),
                    )
                }
                is VideoExportOutcome.Failure -> {
                    val stage = when (outcome.error) {
                        is AppError.Cancelled -> JobStage.READY_FOR_EDITING
                        is AppError.Export4kHardwareFailed -> JobStage.EXPORT_FAILED_4K_OFFER_1080P
                        else -> JobStage.READY_FOR_EDITING
                    }
                    projectRepository.updateJobStage(project.projectId, stage)
                    _state.value = ActiveExportState(
                        projectId = project.projectId,
                        progress = ExportProgress(
                            isRunning = false,
                            outputFileName = outName,
                            format = ExportFormat.BURNED_IN_MP4,
                            resolutionMode = resolutionMode,
                            cancelled = outcome.error.isUserCancellation,
                            error = outcome.error.takeUnless { e -> e.isUserCancellation },
                        ),
                    )
                }
            }
        }
    }

    fun cancelActiveExport() {
        activeExportJob?.cancel()
        val cur = _state.value
        _state.value = cur.copy(
            progress = cur.progress.copy(isRunning = false, cancelled = true, error = null),
        )
    }

    fun resetStateForFormat(projectId: String, format: ExportFormat) {
        if (activeExportJob?.isActive == true) return
        _state.value = ActiveExportState(
            projectId = projectId,
            progress = ExportProgress(format = format),
        )
    }
}
