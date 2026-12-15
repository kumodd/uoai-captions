package com.uoai.captions.feature.processing

import com.uoai.captions.core.caption.CaptionSegmenter
import com.uoai.captions.core.caption.CaptionTranslatorEngine
import com.uoai.captions.core.caption.ChunkStitcher
import com.uoai.captions.core.caption.ChunkTranscriptionPair
import com.uoai.captions.core.caption.GemmaPromptBuilder
import com.uoai.captions.core.caption.RefinementValidator
import com.uoai.captions.core.caption.TimestampAligner
import com.uoai.captions.core.caption.TranslationOutcome
import com.uoai.captions.core.database.ProjectRepository
import com.uoai.captions.core.database.StoredAsrCheckpoint
import com.uoai.captions.core.database.StoredRefinementCheckpoint
import com.uoai.captions.core.media.AudioChunker
import com.uoai.captions.core.media.CacheManager
import com.uoai.captions.core.media.StreamingAudioExtractor
import com.uoai.captions.core.model.AppError
import com.uoai.captions.core.model.AsrRequestConfig
import com.uoai.captions.core.model.AsrSegment
import com.uoai.captions.core.model.AudioChunkDescriptor
import com.uoai.captions.core.model.AudioFormatSpec
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.CaptionProject
import com.uoai.captions.core.model.JobStage
import com.uoai.captions.core.model.MediaMetadataInfo
import com.uoai.captions.core.model.ProcessingProgress
import com.uoai.captions.core.model.ProviderReadinessStatus
import com.uoai.captions.core.model.RawAsrChunkResult
import com.uoai.captions.core.model.RefinementPolicy
import com.uoai.captions.core.model.TimestampGranularity
import com.uoai.captions.core.model.TranslationLanguage
import com.uoai.captions.core.model.TranslationMode
import com.uoai.captions.core.uoai.AsrDataSource
import com.uoai.captions.core.uoai.CancellationCoordinator
import com.uoai.captions.core.uoai.CentralErrorMapper
import com.uoai.captions.core.uoai.ProviderPreflightChecker
import com.uoai.captions.core.uoai.UoaiControlClient
import com.uoai.captions.core.uoai.UoaiSingleFlightExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Deterministic, checkpointed caption pipeline orchestrator (System Design §6).
 * Shared across the Processing screen, Editor retry-refinement, and Foreground Service.
 */
@Singleton
class CaptionPipelineOrchestrator @Inject constructor(
    private val projectRepository: ProjectRepository,
    private val preflightChecker: ProviderPreflightChecker,
    private val controlClient: UoaiControlClient,
    private val asrDataSource: AsrDataSource,
    private val singleFlightExecutor: UoaiSingleFlightExecutor,
    private val cancellationCoordinator: CancellationCoordinator,
    private val audioExtractor: StreamingAudioExtractor,
    private val audioChunker: AudioChunker,
    private val cacheManager: CacheManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _progress = MutableStateFlow<ProcessingProgress?>(null)
    val progress: StateFlow<ProcessingProgress?> = _progress.asStateFlow()

    private var activeJob: Job? = null
    private var timerJob: Job? = null
    private var activeProjectId: String? = null
    private val extractCancelFlag = AtomicBoolean(false)
    private var jobStartedAtMs: Long = 0L

    fun startOrResumePipeline(
        projectId: String,
        policy: RefinementPolicy = RefinementPolicy(),
        onForegroundStateChanged: (running: Boolean, stageTitle: String, detail: String) -> Unit = { _, _, _ -> },
    ) {
        if (activeJob?.isActive == true && activeProjectId == projectId) return
        activeJob?.cancel()
        timerJob?.cancel()
        activeProjectId = projectId
        extractCancelFlag.set(false)
        jobStartedAtMs = System.currentTimeMillis()

        timerJob = scope.launch {
            while (isActive) {
                delay(500L)
                val cur = _progress.value
                if (cur != null && cur.stage.isActiveProcessing) {
                    _progress.value = cur.copy(elapsedMs = System.currentTimeMillis() - jobStartedAtMs)
                }
            }
        }

        activeJob = scope.launch {
            try {
                runPipeline(projectId, policy, onForegroundStateChanged)
            } finally {
                timerJob?.cancel()
                onForegroundStateChanged(false, "", "")
            }
        }
    }

    /**
     * Retries Gemma 4 contextual refinement using the immutable Room raw ASR checkpoints
     * without rerunning ASR and while preserving any user-edited cues (BRD §14.4).
     */
    suspend fun retryRefinementFromCheckpoints(
        projectId: String,
        policy: RefinementPolicy = RefinementPolicy(),
    ): Result<Boolean> {
        val project = projectRepository.getProject(projectId)
            ?: return Result.failure(IllegalStateException("Project not found"))
        val asrCheckpoints = projectRepository.getAsrCheckpoints(projectId)
        if (asrCheckpoints.isEmpty()) {
            return Result.failure(IllegalStateException("No raw ASR baseline found for refinement."))
        }

        val snapshot = preflightChecker.runPreflight()
        if (!snapshot.isLlmReady) {
            return Result.failure(IllegalStateException("Gemma 4 LLM model is not currently loaded in UOAI."))
        }

        val rawSegments = stitchFromCheckpoints(asrCheckpoints, project.durationMs)
        if (rawSegments.isEmpty()) {
            return Result.success(false)
        }

        projectRepository.clearRefinementCheckpoints(projectId)
        val (refinedSegments, fallbackUsed, warning) = runLlmRefinementStage(
            project = project,
            rawSegments = rawSegments,
            modelOverride = snapshot.activeLlmModel?.id,
            contextWindowTokens = snapshot.capabilities?.contextWindowTokens ?: 8_192,
            effectiveMaxOutCap = snapshot.effectiveMaxOutputTokens(null),
            policy = policy,
            onProgressUpdate = { _, _, _ -> },
        )

        val aligned = TimestampAligner.alignSegments(rawSegments, refinedSegments, project.durationMs)
        val generatedCues = CaptionSegmenter.segment(aligned, project.aspectRatio, project.durationMs)

        // Preserve any cue the user manually edited by matching time overlap
        val existingCues = projectRepository.getCues(projectId)
        val userEdited = existingCues.filter { it.isUserEdited }
        val finalCues = if (userEdited.isEmpty()) {
            generatedCues
        } else {
            generatedCues.map { candidate ->
                val matchingManual = userEdited.firstOrNull { manual ->
                    manual.startMs < candidate.endMs && manual.endMs > candidate.startMs
                }
                if (matchingManual != null) {
                    candidate.copy(text = matchingManual.text, isUserEdited = true)
                } else {
                    candidate
                }
            }
        }

        projectRepository.replaceCues(projectId, finalCues)
        projectRepository.updatePipelineOutcomes(
            projectId = projectId,
            fallbackUsed = fallbackUsed,
            warning = warning,
            noSpeechDetected = false,
        )
        return Result.success(!fallbackUsed)
    }

    fun cancelActiveTranslation() {
        cancellationCoordinator.cancelActiveRequestAsync()
    }

    /**
     * Translates all existing project cues locally via Gemma 4 in the UOAI provider
     * and persists both translated cues and target language metadata.
     */
    suspend fun translateProjectCaptions(
        projectId: String,
        targetLanguage: TranslationLanguage,
        mode: TranslationMode = TranslationMode.REPLACE,
        onProgress: (completedWindows: Int, totalWindows: Int) -> Unit = { _, _ -> },
    ): Result<TranslationOutcome> = withContext(Dispatchers.IO) {
        var modelForError = "auto"
        try {
            val project = projectRepository.getProject(projectId)
                ?: return@withContext Result.failure(IllegalStateException("Project not found"))
            modelForError = project.llmModelId.ifBlank { "auto" }
            val cues = projectRepository.getCues(projectId)
            if (cues.isEmpty()) {
                return@withContext Result.success(
                    TranslationOutcome(
                        cues = emptyList(),
                        targetLanguage = targetLanguage,
                        mode = mode,
                        translatedCount = 0,
                        fallbackCount = 0,
                    ),
                )
            }

            val snapshot = preflightChecker.runPreflight()
            if (!snapshot.isLlmReady) {
                val msg = when (snapshot.readinessStatus) {
                    ProviderReadinessStatus.PROVIDER_STOPPED ->
                        "UOAI Provider service is stopped. Tap Open UOAI to wake it, then retry."
                    ProviderReadinessStatus.PROVIDER_NOT_INSTALLED ->
                        "UOAI Provider is not installed on this device."
                    ProviderReadinessStatus.REGISTRATION_REQUIRED ->
                        "App authorization with UOAI expired. Reconnect in Home -> Setup."
                    else ->
                        "Gemma 4 LLM is not loaded in UOAI. Tap Open UOAI to load a local LLM, then retry."
                }
                return@withContext Result.failure(IllegalStateException(msg))
            }

            modelForError = snapshot.activeLlmModel?.id?.takeIf { it.isNotBlank() } ?: "auto"
            val outcome = runCuesTranslation(
                project = project,
                cues = cues,
                targetLanguage = targetLanguage,
                mode = mode,
                modelId = modelForError,
                contextWindowTokens = snapshot.capabilities?.contextWindowTokens ?: 8_192,
                effectiveMaxOutCap = snapshot.effectiveMaxOutputTokens(null),
                onProgress = { completed, total, _ -> onProgress(completed, total) },
            )

            projectRepository.replaceCues(projectId, outcome.cues)
            projectRepository.upsertProject(
                project.copy(
                    targetLanguageCode = targetLanguage.code,
                    translationMode = mode,
                ),
            )
            Result.success(outcome)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (CentralErrorMapper.isCancellation(t)) {
                throw CancellationException("Translation cancelled", t)
            }
            val mapped = CentralErrorMapper.map(t, modelForError)
            Result.failure(IllegalStateException(mapped.message, t))
        }
    }

    /**
     * Two-Plane Real Cancellation (BRD §20.2 / System Design §6.2):
     * Halts local extraction/processing AND sends POST /v1/cancel to UOAI, cleans temp cache,
     * and transitions silently to CANCELLED without error dialogs.
     */
    fun cancelActiveJob() {
        val projId = activeProjectId
        extractCancelFlag.set(true)
        _progress.value = _progress.value?.copy(
            stage = JobStage.CANCELLING,
            stageTitle = "Cancelling...",
            detail = "Stopping local work and notifying UOAI provider",
            fraction = null,
        )
        val reqId = _progress.value?.activeRequestId ?: singleFlightExecutor.currentRequestId
        cancellationCoordinator.cancelActiveRequestAsync(reqId)
        activeJob?.cancel(CancellationException("User cancelled caption job"))
        timerJob?.cancel()

        if (projId != null) {
            scope.launch {
                projectRepository.updateJobStage(projId, JobStage.CANCELLED)
                cacheManager.cleanupJob(projId)
                _progress.value = ProcessingProgress(
                    projectId = projId,
                    stage = JobStage.CANCELLED,
                    stageTitle = "Cancelled",
                    detail = "Processing stopped and temporary files cleaned up.",
                    elapsedMs = System.currentTimeMillis() - jobStartedAtMs,
                )
            }
        }
    }

    fun clearProgress() {
        if (activeJob?.isActive != true) {
            _progress.value = null
        }
    }

    private suspend fun runPipeline(
        projectId: String,
        policy: RefinementPolicy,
        onForeground: (Boolean, String, String) -> Unit,
    ) {
        val project = projectRepository.getProject(projectId) ?: run {
            emitError(projectId, AppError.Generic("Project Missing", "Unable to load selected video project."))
            return
        }

        try {
            // Stage 0: Provider Preflight Gate
            emitStage(projectId, JobStage.PREFLIGHT_CHECKING, "Checking UOAI Readiness", "Verifying local models and permissions...", null, onForeground = onForeground)
            projectRepository.updateJobStage(projectId, JobStage.PREFLIGHT_CHECKING)

            val preflight = preflightChecker.runPreflight()
            when (preflight.readinessStatus) {
                ProviderReadinessStatus.PROVIDER_NOT_INSTALLED -> {
                    failRecoverable(projectId, AppError.ProviderNotInstalled())
                    return
                }
                ProviderReadinessStatus.PROVIDER_STOPPED -> {
                    failRecoverable(projectId, AppError.ProviderStopped(preflight.statusDetail))
                    return
                }
                ProviderReadinessStatus.REGISTRATION_REQUIRED -> {
                    failRecoverable(projectId, AppError.RegistrationRequired(preflight.statusDetail))
                    return
                }
                ProviderReadinessStatus.MODEL_NOT_INSTALLED -> {
                    failRecoverable(projectId, AppError.ModelNotInstalled(preflight.statusDetail))
                    return
                }
                ProviderReadinessStatus.MODEL_NOT_LOADED -> {
                    failRecoverable(projectId, AppError.ModelNotLoaded(preflight.statusDetail))
                    return
                }
                ProviderReadinessStatus.LOCAL_AUDIO_NOT_READY -> {
                    failRecoverable(projectId, AppError.ModelNotLoaded(preflight.statusDetail))
                    return
                }
                ProviderReadinessStatus.EXTERNAL_AUDIO_PROVIDER_ACTIVE -> {
                    if (!project.externalAudioConsent) {
                        projectRepository.updateJobStage(projectId, JobStage.AWAITING_EXTERNAL_AUDIO_CONSENT)
                        emitError(
                            projectId,
                            AppError.ExternalAudioConsentRequired(preflight.activeAudioProviderName ?: "External Provider"),
                            stage = JobStage.AWAITING_EXTERNAL_AUDIO_CONSENT,
                        )
                        return
                    }
                }
                ProviderReadinessStatus.LOCAL_AI_READY -> {
                    if (preflight.isProviderExternal(project.asrProviderId) && !project.externalAudioConsent) {
                        projectRepository.updateJobStage(projectId, JobStage.AWAITING_EXTERNAL_AUDIO_CONSENT)
                        emitError(
                            projectId,
                            AppError.ExternalAudioConsentRequired(project.asrProviderId),
                            stage = JobStage.AWAITING_EXTERNAL_AUDIO_CONSENT,
                        )
                        return
                    }
                }
            }

            // Storage check before extraction
            val requiredStorage = MediaMetadataInfo.computeRequiredStorageBytes(project.fileSizeBytes)
            val availableStorage = cacheManager.availableStorageBytes()
            if (availableStorage < requiredStorage) {
                failRecoverable(
                    projectId,
                    AppError.InsufficientStorage(
                        requiredMb = requiredStorage / (1024L * 1024L),
                        availableMb = availableStorage / (1024L * 1024L),
                    ),
                )
                return
            }

            // Stage 1 & 2: Check existing ASR checkpoints to resume without redoing finished work (BRD §20.3)
            val existingCheckpoints = projectRepository.getAsrCheckpoints(projectId).associateBy { it.chunkIndex }.toMutableMap()
            val audioSpec = AudioFormatSpec()
            val providerUploadLimit = preflight.audioStatus?.maxUploadBytes ?: audioSpec.maxPayloadBytes
            val providerMaxDurationSec = preflight.audioStatus?.maxAudioDurationSec ?: 600

            val extractedWav = cacheManager.extractedAudioFile(projectId)
            val chunksDir = File(cacheManager.jobDir(projectId), "chunks")

            // Only extract audio if we do not already have a complete raw ASR baseline from prior checkpoint
            val chunks: List<AudioChunkDescriptor> = if (
                project.jobStage in setOf(
                    JobStage.REFINING_WITH_LLM,
                    JobStage.ALIGNING_AND_SEGMENTING,
                    JobStage.TRANSLATING_CAPTIONS,
                ) &&
                existingCheckpoints.isNotEmpty()
            ) {
                emptyList()
            } else {
                emitStage(
                    projectId,
                    JobStage.EXTRACTING_AUDIO,
                    "Extracting Audio",
                    "Decoding audio track locally to 16 kHz mono WAV...",
                    0f,
                    onForeground = onForeground,
                )
                projectRepository.updateJobStage(projectId, JobStage.EXTRACTING_AUDIO)

                if (!extractedWav.exists() || extractedWav.length() <= 44L) {
                    audioExtractor.extractToWav(
                        sourceUriString = project.sourceUri,
                        outputFile = extractedWav,
                        spec = audioSpec,
                        expectedDurationMs = project.durationMs,
                        cancelFlag = extractCancelFlag,
                        onProgress = { frac ->
                            emitStage(
                                projectId,
                                JobStage.EXTRACTING_AUDIO,
                                "Extracting Audio",
                                "Streaming audio decode (${(frac * 100).toInt()}%)",
                                frac,
                                onForeground = onForeground,
                            )
                        },
                    )
                }

                audioChunker.chunkWavFile(
                    sourceWav = extractedWav,
                    outputDir = chunksDir,
                    spec = audioSpec,
                    providerMaxUploadBytes = providerUploadLimit,
                    providerMaxDurationSec = providerMaxDurationSec,
                )
            }

            // Stage 2: Sequential single-flight ASR transcription with chunk-by-chunk Room checkpointing
            if (chunks.isNotEmpty()) {
                projectRepository.updateJobStage(projectId, JobStage.CHUNKING_AND_TRANSCRIBING)
                val asrConfig = AsrRequestConfig(
                    providerId = project.asrProviderId.takeUnless { it == "auto" },
                    modelId = project.asrModelId,
                    language = project.language.takeUnless { it == "auto" },
                    script = project.script,
                    timestamps = true,
                    useStreaming = false,
                )

                for (chunk in chunks) {
                    if (existingCheckpoints.containsKey(chunk.chunkIndex)) {
                        continue // Resume cleanly past already checkpointed chunks
                    }
                    val detail = "Transcribing chunk ${chunk.chunkIndex + 1} of ${chunks.size} via UOAI"
                    emitStage(
                        projectId = projectId,
                        stage = JobStage.CHUNKING_AND_TRANSCRIBING,
                        title = "Transcribing Speech",
                        detail = detail,
                        fraction = if (chunks.size > 1) chunk.chunkIndex.toFloat() / chunks.size.toFloat() else null,
                        completedUnits = chunk.chunkIndex,
                        totalUnits = chunks.size,
                        onForeground = onForeground,
                    )

                    val chunkResult = singleFlightExecutor.execute(
                        onUnauthorized = { controlClient.clearCredentials() },
                    ) { onReqId, cancelRegistrar ->
                        asrDataSource.transcribeChunk(
                            chunk = chunk,
                            config = asrConfig,
                            onRequestIdAssigned = { id ->
                                onReqId(id)
                                _progress.value = _progress.value?.copy(activeRequestId = id)
                            },
                            cancelRegistrar = cancelRegistrar,
                        )
                    }

                    val checkpoint = StoredAsrCheckpoint(
                        chunkIndex = chunk.chunkIndex,
                        offsetMs = chunk.offsetMs,
                        durationMs = chunk.durationMs,
                        overlapPrefixMs = chunk.overlapPrefixMs,
                        granularity = chunkResult.granularity,
                        segments = chunkResult.segments,
                        rawText = chunkResult.text,
                        completedAtMs = System.currentTimeMillis(),
                    )
                    projectRepository.saveAsrCheckpoint(projectId, checkpoint)
                    existingCheckpoints[chunk.chunkIndex] = checkpoint
                }
            }

            // Stitch immutable raw ASR baseline from all checkpoints
            val orderedCheckpoints = existingCheckpoints.values.sortedBy { it.chunkIndex }
            val rawSegments = stitchFromCheckpoints(orderedCheckpoints, project.durationMs)

            // Handle empty / no speech detected gracefully (BRD §12)
            if (rawSegments.isEmpty()) {
                projectRepository.replaceCues(projectId, emptyList())
                projectRepository.updatePipelineOutcomes(
                    projectId = projectId,
                    fallbackUsed = false,
                    warning = null,
                    noSpeechDetected = true,
                )
                projectRepository.updateJobStage(projectId, JobStage.READY_FOR_EDITING)
                cacheManager.cleanupJob(projectId)
                emitStage(
                    projectId,
                    JobStage.READY_FOR_EDITING,
                    "No Speech Detected",
                    "Opening editor so you can add manual captions.",
                    1f,
                    onForeground = onForeground,
                )
                return
            }

            // Stage 3: Gemma 4 Context-Aware Transcript Refinement (with automatic raw ASR fallback)
            var refinedSegments = rawSegments
            var fallbackUsed = false
            var refinementWarning: String? = null

            if (project.llmRefinementEnabled) {
                projectRepository.updateJobStage(projectId, JobStage.REFINING_WITH_LLM)
                if (!preflight.isLlmReady) {
                    fallbackUsed = true
                    refinementWarning = "Gemma 4 LLM was not loaded in UOAI; preserved raw ASR transcript."
                } else {
                    val contextWindow = preflight.capabilities?.contextWindowTokens ?: 8_192
                    val maxOutCap = preflight.effectiveMaxOutputTokens(null)
                    val (refined, usedFb, warn) = runLlmRefinementStage(
                        project = project,
                        rawSegments = rawSegments,
                        modelOverride = preflight.activeLlmModel?.id,
                        contextWindowTokens = contextWindow,
                        effectiveMaxOutCap = maxOutCap,
                        policy = policy,
                    ) { completedWin, totalWin, reqId ->
                        emitStage(
                            projectId = projectId,
                            stage = JobStage.REFINING_WITH_LLM,
                            title = "Refining Transcript with Gemma 4",
                            detail = "Proofreading window ${completedWin + 1} of $totalWin (names, grammar, punctuation)",
                            fraction = if (totalWin > 1) completedWin.toFloat() / totalWin.toFloat() else null,
                            completedUnits = completedWin,
                            totalUnits = totalWin,
                            activeRequestId = reqId,
                            onForeground = onForeground,
                        )
                    }
                    refinedSegments = refined
                    fallbackUsed = usedFb
                    refinementWarning = warn
                }
            }

            // Stage 4: Timestamp Alignment & Orientation-Aware Segmentation
            emitStage(
                projectId,
                JobStage.ALIGNING_AND_SEGMENTING,
                "Building & Synchronizing Captions",
                "Anchoring timestamps and wrapping lines for ${project.aspectRatio.displayLabel}...",
                null,
                onForeground = onForeground,
            )
            projectRepository.updateJobStage(projectId, JobStage.ALIGNING_AND_SEGMENTING)

            val aligned = TimestampAligner.alignSegments(rawSegments, refinedSegments, project.durationMs)
            var cues = CaptionSegmenter.segment(aligned, project.aspectRatio, project.durationMs)

            // Optional Stage 3b: On-device caption translation via Gemma 4
            val targetTranslationLang = TranslationLanguage.fromCode(project.targetLanguageCode)
            if (targetTranslationLang != null && cues.isNotEmpty()) {
                if (!preflight.isLlmReady) {
                    val msg = "Gemma 4 LLM unavailable; kept original transcript without translating to ${targetTranslationLang.displayName}."
                    refinementWarning = listOfNotNull(refinementWarning, msg).joinToString(" ")
                } else {
                    projectRepository.updateJobStage(projectId, JobStage.TRANSLATING_CAPTIONS)
                    val translationOutcome = runCuesTranslation(
                        project = project,
                        cues = cues,
                        targetLanguage = targetTranslationLang,
                        mode = project.translationMode,
                        contextWindowTokens = preflight.capabilities?.contextWindowTokens ?: 8_192,
                        effectiveMaxOutCap = preflight.effectiveMaxOutputTokens(null),
                    ) { completedWin, totalWin, reqId ->
                        emitStage(
                            projectId = projectId,
                            stage = JobStage.TRANSLATING_CAPTIONS,
                            title = "Translating to ${targetTranslationLang.displayName}",
                            detail = "Translating window ${minOf(completedWin + 1, totalWin)} of $totalWin locally with Gemma 4",
                            fraction = if (totalWin > 0) completedWin.toFloat() / totalWin.toFloat() else null,
                            completedUnits = completedWin,
                            totalUnits = totalWin,
                            activeRequestId = reqId,
                            onForeground = onForeground,
                        )
                    }
                    cues = translationOutcome.cues
                    translationOutcome.warning?.let { transWarn ->
                        refinementWarning = listOfNotNull(refinementWarning, transWarn).joinToString(" ")
                    }
                }
            }

            projectRepository.replaceCues(projectId, cues)
            projectRepository.updatePipelineOutcomes(
                projectId = projectId,
                fallbackUsed = fallbackUsed,
                warning = refinementWarning,
                noSpeechDetected = false,
            )
            projectRepository.updateJobStage(projectId, JobStage.READY_FOR_EDITING)
            cacheManager.cleanupJob(projectId)

            emitStage(
                projectId,
                JobStage.READY_FOR_EDITING,
                "Captions Ready",
                "${cues.size} synchronized caption cues built.",
                1f,
                onForeground = onForeground,
            )
        } catch (t: Throwable) {
            if (CentralErrorMapper.isCancellation(t)) {
                projectRepository.updateJobStage(projectId, JobStage.CANCELLED)
                cacheManager.cleanupJob(projectId)
                _progress.value = ProcessingProgress(
                    projectId = projectId,
                    stage = JobStage.CANCELLED,
                    stageTitle = "Cancelled",
                    detail = "Processing cancelled cleanly.",
                    elapsedMs = System.currentTimeMillis() - jobStartedAtMs,
                )
            } else {
                val appError = CentralErrorMapper.map(t, project.asrModelId)
                failRecoverable(projectId, appError)
            }
        }
    }

    private suspend fun runLlmRefinementStage(
        project: CaptionProject,
        rawSegments: List<AsrSegment>,
        modelOverride: String? = null,
        contextWindowTokens: Int,
        effectiveMaxOutCap: Int,
        policy: RefinementPolicy,
        onProgressUpdate: (completedWin: Int, totalWin: Int, reqId: String?) -> Unit,
    ): Triple<List<AsrSegment>, Boolean, String?> {
        val activeModelId = modelOverride?.takeIf { it.isNotBlank() } ?: "auto"
        val plans = GemmaPromptBuilder.planWindows(
            segments = rawSegments,
            contextWindowTokens = contextWindowTokens,
            effectiveMaxOutputCap = effectiveMaxOutCap,
            policy = policy,
        )
        val existingWindows = projectRepository.getRefinementCheckpoints(project.projectId)
            .associateBy { it.windowIndex }

        val outputSegments = mutableListOf<AsrSegment>()
        var glossary = emptyList<String>()
        var anyFallback = false
        val warnings = mutableListOf<String>()

        for (plan in plans) {
            val cached = existingWindows[plan.windowIndex]
            if (cached != null) {
                outputSegments += cached.segments
                glossary = cached.glossary
                if (cached.fallbackUsed) anyFallback = true
                continue
            }

            onProgressUpdate(plan.windowIndex, plans.size, null)
            val userPrompt = GemmaPromptBuilder.buildUserPrompt(
                plan = plan,
                glossary = glossary,
                languageHint = project.language,
            )

            try {
                val completion = singleFlightExecutor.execute(
                    onUnauthorized = { controlClient.clearCredentials() },
                ) { onReqId, cancelReg ->
                    controlClient.chatCompletion(
                        model = activeModelId,
                        systemPrompt = GemmaPromptBuilder.SYSTEM_PROMPT,
                        userPrompt = userPrompt,
                        temperature = policy.temperature,
                        maxTokens = plan.maxOutputTokens,
                        onRequestIdAssigned = { id ->
                            onReqId(id)
                            onProgressUpdate(plan.windowIndex, plans.size, id)
                        },
                        cancelRegistrar = cancelReg,
                    )
                }

                val validated = RefinementValidator.validateWindow(
                    windowIndex = plan.windowIndex,
                    originalSegments = plan.targetSegments,
                    rawModelOutput = completion.content,
                    existingGlossary = glossary,
                    policy = policy,
                )
                outputSegments += validated.segments
                glossary = validated.updatedGlossary
                if (validated.usedFallback) {
                    anyFallback = true
                    validated.fallbackReason?.let { warnings += it }
                }
                projectRepository.saveRefinementCheckpoint(
                    project.projectId,
                    StoredRefinementCheckpoint(
                        windowIndex = plan.windowIndex,
                        segments = validated.segments,
                        glossary = glossary,
                        validationStatus = if (validated.usedFallback) "PARTIAL_OR_FALLBACK" else "VALID",
                        fallbackUsed = validated.usedFallback,
                        completedAtMs = System.currentTimeMillis(),
                    ),
                )
            } catch (t: Throwable) {
                if (CentralErrorMapper.isCancellation(t)) throw t
                // Non-destructive raw ASR fallback per BRD §14.4
                anyFallback = true
                val errMsg = CentralErrorMapper.map(t, project.llmModelId).message
                warnings += "Window ${plan.windowIndex + 1} kept raw ASR ($errMsg)"
                outputSegments += plan.targetSegments
                projectRepository.saveRefinementCheckpoint(
                    project.projectId,
                    StoredRefinementCheckpoint(
                        windowIndex = plan.windowIndex,
                        segments = plan.targetSegments,
                        glossary = glossary,
                        validationStatus = "ERROR_FALLBACK",
                        fallbackUsed = true,
                        completedAtMs = System.currentTimeMillis(),
                    ),
                )
            }
        }

        val combinedWarning = warnings.distinct().take(2).joinToString(" ").ifBlank { null }
        return Triple(outputSegments, anyFallback, combinedWarning)
    }

    private suspend fun runCuesTranslation(
        project: CaptionProject,
        cues: List<CaptionCue>,
        targetLanguage: TranslationLanguage,
        mode: TranslationMode,
        modelId: String = "auto",
        contextWindowTokens: Int,
        effectiveMaxOutCap: Int,
        onProgress: (completedWin: Int, totalWin: Int, reqId: String?) -> Unit,
    ): TranslationOutcome = CaptionTranslatorEngine.translateAll(
        cues = cues,
        targetLanguage = targetLanguage,
        mode = mode,
        aspectRatio = project.aspectRatio,
        contextWindowTokens = contextWindowTokens,
        effectiveMaxOutputCap = effectiveMaxOutCap,
        onProgress = { completed, total -> onProgress(completed, total, null) },
    ) { systemPrompt, userPrompt, maxTokens, windowIdx, totalWindows ->
        val completion = singleFlightExecutor.execute(
            onUnauthorized = { controlClient.clearCredentials() },
        ) { onReqId, cancelReg ->
            controlClient.chatCompletion(
                model = modelId.ifBlank { "auto" },
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                temperature = 0.2f,
                maxTokens = maxTokens,
                onRequestIdAssigned = { id ->
                    onReqId(id)
                    onProgress(windowIdx, totalWindows, id)
                },
                cancelRegistrar = cancelReg,
            )
        }
        completion.content
    }

    private fun stitchFromCheckpoints(
        checkpoints: List<StoredAsrCheckpoint>,
        videoDurationMs: Long,
    ): List<AsrSegment> {
        val pairs = checkpoints.map { cp ->
            ChunkTranscriptionPair(
                chunk = AudioChunkDescriptor(
                    chunkIndex = cp.chunkIndex,
                    filePath = "",
                    offsetMs = cp.offsetMs,
                    durationMs = cp.durationMs,
                    overlapPrefixMs = cp.overlapPrefixMs,
                ),
                result = RawAsrChunkResult(
                    text = cp.rawText,
                    segments = cp.segments,
                    granularity = cp.granularity,
                ),
            )
        }
        return ChunkStitcher.stitch(pairs, videoDurationMs)
    }

    private suspend fun failRecoverable(projectId: String, error: AppError) {
        projectRepository.updateJobStage(projectId, JobStage.FAILED_RECOVERABLE)
        emitError(projectId, error, stage = JobStage.FAILED_RECOVERABLE)
    }

    private fun emitError(
        projectId: String,
        error: AppError,
        stage: JobStage = JobStage.FAILED_RECOVERABLE,
    ) {
        val prevStage = _progress.value?.let { cur ->
            if (cur.stage.isActiveProcessing) cur.stage else cur.lastActiveStage
        }
        _progress.value = ProcessingProgress(
            projectId = projectId,
            stage = stage,
            stageTitle = error.title,
            detail = error.message,
            fraction = null,
            elapsedMs = System.currentTimeMillis() - jobStartedAtMs,
            lastActiveStage = prevStage,
            error = error,
        )
    }

    private fun emitStage(
        projectId: String,
        stage: JobStage,
        title: String,
        detail: String,
        fraction: Float?,
        completedUnits: Int = 0,
        totalUnits: Int = 0,
        activeRequestId: String? = null,
        onForeground: (Boolean, String, String) -> Unit,
    ) {
        _progress.value = ProcessingProgress(
            projectId = projectId,
            stage = stage,
            stageTitle = title,
            detail = detail,
            fraction = fraction,
            completedUnits = completedUnits,
            totalUnits = totalUnits,
            elapsedMs = System.currentTimeMillis() - jobStartedAtMs,
            activeRequestId = activeRequestId ?: _progress.value?.activeRequestId,
            lastActiveStage = stage,
        )
        onForeground(stage.isActiveProcessing, title, detail)
    }
}
