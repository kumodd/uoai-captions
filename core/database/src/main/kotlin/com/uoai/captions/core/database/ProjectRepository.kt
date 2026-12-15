package com.uoai.captions.core.database

import com.uoai.captions.core.database.dao.CaptionCueDao
import com.uoai.captions.core.database.dao.CaptionStyleDao
import com.uoai.captions.core.database.dao.CheckpointDao
import com.uoai.captions.core.database.dao.ProjectDao
import com.uoai.captions.core.database.entity.CaptionCueEntity
import com.uoai.captions.core.database.entity.CaptionStyleEntity
import com.uoai.captions.core.database.entity.ProjectEntity
import com.uoai.captions.core.database.entity.RawAsrCheckpointEntity
import com.uoai.captions.core.database.entity.RefinementCheckpointEntity
import com.uoai.captions.core.model.AsrSegment
import com.uoai.captions.core.model.CaptionBackgroundMode
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.CaptionFontFamily
import com.uoai.captions.core.model.CaptionHorizontalAlign
import com.uoai.captions.core.model.CaptionProject
import com.uoai.captions.core.model.CaptionStyle
import com.uoai.captions.core.model.CaptionVerticalPosition
import com.uoai.captions.core.model.JobStage
import com.uoai.captions.core.model.TimestampGranularity
import com.uoai.captions.core.model.TranslationMode
import com.uoai.captions.core.model.WordToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

data class StoredAsrCheckpoint(
    val chunkIndex: Int,
    val offsetMs: Long,
    val durationMs: Long,
    val overlapPrefixMs: Long,
    val granularity: TimestampGranularity,
    val segments: List<AsrSegment>,
    val rawText: String,
    val completedAtMs: Long,
)

data class StoredRefinementCheckpoint(
    val windowIndex: Int,
    val segments: List<AsrSegment>,
    val glossary: List<String>,
    val validationStatus: String,
    val fallbackUsed: Boolean,
    val completedAtMs: Long,
)

interface ProjectRepository {
    fun observeRecentProjects(): Flow<List<CaptionProject>>
    fun observeProject(projectId: String): Flow<CaptionProject?>
    suspend fun getProject(projectId: String): CaptionProject?
    suspend fun upsertProject(project: CaptionProject)
    suspend fun updateJobStage(projectId: String, stage: JobStage)
    suspend fun updatePipelineOutcomes(
        projectId: String,
        fallbackUsed: Boolean,
        warning: String?,
        noSpeechDetected: Boolean,
    )
    suspend fun updateExportResult(projectId: String, exportUri: String?, stage: JobStage)
    suspend fun deleteProject(projectId: String)

    suspend fun saveAsrCheckpoint(projectId: String, checkpoint: StoredAsrCheckpoint)
    suspend fun getAsrCheckpoints(projectId: String): List<StoredAsrCheckpoint>
    suspend fun clearAsrCheckpoints(projectId: String)

    suspend fun saveRefinementCheckpoint(projectId: String, checkpoint: StoredRefinementCheckpoint)
    suspend fun getRefinementCheckpoints(projectId: String): List<StoredRefinementCheckpoint>
    suspend fun clearRefinementCheckpoints(projectId: String)

    fun observeCues(projectId: String): Flow<List<CaptionCue>>
    suspend fun getCues(projectId: String): List<CaptionCue>
    suspend fun replaceCues(projectId: String, cues: List<CaptionCue>)

    fun observeStyle(projectId: String): Flow<CaptionStyle>
    suspend fun getStyle(projectId: String): CaptionStyle
    suspend fun saveStyle(projectId: String, style: CaptionStyle)
}

@Singleton
class RoomProjectRepository @Inject constructor(
    private val projectDao: ProjectDao,
    private val checkpointDao: CheckpointDao,
    private val captionCueDao: CaptionCueDao,
    private val captionStyleDao: CaptionStyleDao,
) : ProjectRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun observeRecentProjects(): Flow<List<CaptionProject>> =
        projectDao.observeAllProjects().map { list -> list.map { it.toDomain() } }.flowOn(Dispatchers.Default)

    override fun observeProject(projectId: String): Flow<CaptionProject?> =
        projectDao.observeProject(projectId).map { it?.toDomain() }.flowOn(Dispatchers.Default)

    override suspend fun getProject(projectId: String): CaptionProject? = withContext(Dispatchers.IO) {
        projectDao.getProject(projectId)?.toDomain()
    }

    override suspend fun upsertProject(project: CaptionProject) = withContext(Dispatchers.IO) {
        projectDao.upsertProject(project.copy(updatedAtMs = System.currentTimeMillis()).toEntity())
    }

    override suspend fun updateJobStage(projectId: String, stage: JobStage) = withContext(Dispatchers.IO) {
        projectDao.updateJobStage(projectId, stage.name, System.currentTimeMillis())
    }

    override suspend fun updatePipelineOutcomes(
        projectId: String,
        fallbackUsed: Boolean,
        warning: String?,
        noSpeechDetected: Boolean,
    ) = withContext(Dispatchers.IO) {
        projectDao.updatePipelineOutcomes(
            projectId = projectId,
            fallbackUsed = fallbackUsed,
            warning = warning,
            noSpeechDetected = noSpeechDetected,
            updatedAtMs = System.currentTimeMillis(),
        )
    }

    override suspend fun updateExportResult(projectId: String, exportUri: String?, stage: JobStage) = withContext(Dispatchers.IO) {
        projectDao.updateExportResult(projectId, exportUri, stage.name, System.currentTimeMillis())
    }

    override suspend fun deleteProject(projectId: String) = withContext(Dispatchers.IO) {
        projectDao.deleteProject(projectId)
    }

    override suspend fun saveAsrCheckpoint(projectId: String, checkpoint: StoredAsrCheckpoint) = withContext(Dispatchers.IO) {
        checkpointDao.upsertAsrCheckpoint(
            RawAsrCheckpointEntity(
                projectId = projectId,
                chunkIndex = checkpoint.chunkIndex,
                offsetMs = checkpoint.offsetMs,
                durationMs = checkpoint.durationMs,
                overlapPrefixMs = checkpoint.overlapPrefixMs,
                timestampGranularity = checkpoint.granularity.name,
                rawSegmentsJson = json.encodeToString(ListSerializer(AsrSegment.serializer()), checkpoint.segments),
                rawText = checkpoint.rawText,
                completedAtMs = checkpoint.completedAtMs,
            ),
        )
    }

    override suspend fun getAsrCheckpoints(projectId: String): List<StoredAsrCheckpoint> = withContext(Dispatchers.IO) {
        checkpointDao.getAsrCheckpoints(projectId).map { entity ->
            StoredAsrCheckpoint(
                chunkIndex = entity.chunkIndex,
                offsetMs = entity.offsetMs,
                durationMs = entity.durationMs,
                overlapPrefixMs = entity.overlapPrefixMs,
                granularity = runCatching { TimestampGranularity.valueOf(entity.timestampGranularity) }
                    .getOrDefault(TimestampGranularity.SEGMENT),
                segments = runCatching {
                    json.decodeFromString(ListSerializer(AsrSegment.serializer()), entity.rawSegmentsJson)
                }.getOrDefault(emptyList()),
                rawText = entity.rawText,
                completedAtMs = entity.completedAtMs,
            )
        }
    }

    override suspend fun clearAsrCheckpoints(projectId: String) = withContext(Dispatchers.IO) {
        checkpointDao.clearAsrCheckpoints(projectId)
    }

    override suspend fun saveRefinementCheckpoint(projectId: String, checkpoint: StoredRefinementCheckpoint) = withContext(Dispatchers.IO) {
        checkpointDao.upsertRefinementCheckpoint(
            RefinementCheckpointEntity(
                projectId = projectId,
                windowIndex = checkpoint.windowIndex,
                refinedSegmentsJson = json.encodeToString(ListSerializer(AsrSegment.serializer()), checkpoint.segments),
                glossarySnapshotJson = json.encodeToString(ListSerializer(String.serializer()), checkpoint.glossary),
                validationStatus = checkpoint.validationStatus,
                fallbackUsed = checkpoint.fallbackUsed,
                completedAtMs = checkpoint.completedAtMs,
            ),
        )
    }

    override suspend fun getRefinementCheckpoints(projectId: String): List<StoredRefinementCheckpoint> = withContext(Dispatchers.IO) {
        checkpointDao.getRefinementCheckpoints(projectId).map { entity ->
            StoredRefinementCheckpoint(
                windowIndex = entity.windowIndex,
                segments = runCatching {
                    json.decodeFromString(ListSerializer(AsrSegment.serializer()), entity.refinedSegmentsJson)
                }.getOrDefault(emptyList()),
                glossary = runCatching {
                    json.decodeFromString(ListSerializer(String.serializer()), entity.glossarySnapshotJson)
                }.getOrDefault(emptyList()),
                validationStatus = entity.validationStatus,
                fallbackUsed = entity.fallbackUsed,
                completedAtMs = entity.completedAtMs,
            )
        }
    }

    override suspend fun clearRefinementCheckpoints(projectId: String) = withContext(Dispatchers.IO) {
        checkpointDao.clearRefinementCheckpoints(projectId)
    }

    override fun observeCues(projectId: String): Flow<List<CaptionCue>> =
        captionCueDao.observeCues(projectId).map { list -> list.map { it.toDomain(json) } }.flowOn(Dispatchers.Default)

    override suspend fun getCues(projectId: String): List<CaptionCue> = withContext(Dispatchers.IO) {
        captionCueDao.getCues(projectId).map { it.toDomain(json) }
    }

    override suspend fun replaceCues(projectId: String, cues: List<CaptionCue>) = withContext(Dispatchers.IO) {
        val entities = cues.mapIndexed { index, cue ->
            CaptionCueEntity(
                cueId = cue.cueId,
                projectId = projectId,
                orderIndex = index,
                startMs = cue.startMs,
                endMs = cue.endMs,
                text = cue.text,
                isUserEdited = cue.isUserEdited,
                wordTimingsJson = if (cue.wordTimings.isEmpty()) {
                    null
                } else {
                    json.encodeToString(ListSerializer(WordToken.serializer()), cue.wordTimings)
                },
                highlightedWordsJson = if (cue.highlightedWordIndices.isEmpty()) {
                    null
                } else {
                    json.encodeToString(ListSerializer(Int.serializer()), cue.highlightedWordIndices)
                },
            )
        }
        captionCueDao.replaceCues(projectId, entities)
    }

    override fun observeStyle(projectId: String): Flow<CaptionStyle> =
        captionStyleDao.observeStyle(projectId).map { it?.toDomain() ?: CaptionStyle() }.flowOn(Dispatchers.Default)

    override suspend fun getStyle(projectId: String): CaptionStyle = withContext(Dispatchers.IO) {
        captionStyleDao.getStyle(projectId)?.toDomain() ?: CaptionStyle()
    }

    override suspend fun saveStyle(projectId: String, style: CaptionStyle) = withContext(Dispatchers.IO) {
        captionStyleDao.upsertStyle(style.toEntity(projectId))
    }

    private fun ProjectEntity.toDomain(): CaptionProject = CaptionProject(
        projectId = projectId,
        sourceUri = sourceUri,
        fileName = fileName,
        fileSizeBytes = fileSizeBytes,
        durationMs = durationMs,
        widthPx = widthPx,
        heightPx = heightPx,
        rotationDegrees = rotationDegrees,
        fps = fps,
        containerMimeType = containerMimeType,
        videoCodec = videoCodec,
        audioCodec = audioCodec,
        thumbnailPath = thumbnailPath,
        jobStage = runCatching { JobStage.valueOf(jobStage) }.getOrDefault(JobStage.IDLE),
        asrProviderId = asrProviderId,
        asrModelId = asrModelId,
        language = language,
        script = script,
        llmRefinementEnabled = llmRefinementEnabled,
        llmModelId = llmModelId,
        targetLanguageCode = targetLanguageCode,
        translationMode = TranslationMode.fromStored(translationMode),
        externalAudioConsent = externalAudioConsent,
        refinementFallbackUsed = refinementFallbackUsed,
        refinementWarning = refinementWarning,
        noSpeechDetected = noSpeechDetected,
        lastExportUri = lastExportUri,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
    )

    private fun CaptionProject.toEntity(): ProjectEntity = ProjectEntity(
        projectId = projectId,
        sourceUri = sourceUri,
        fileName = fileName,
        fileSizeBytes = fileSizeBytes,
        durationMs = durationMs,
        widthPx = widthPx,
        heightPx = heightPx,
        rotationDegrees = rotationDegrees,
        fps = fps,
        containerMimeType = containerMimeType,
        videoCodec = videoCodec,
        audioCodec = audioCodec,
        thumbnailPath = thumbnailPath,
        jobStage = jobStage.name,
        asrProviderId = asrProviderId,
        asrModelId = asrModelId,
        language = language,
        script = script,
        llmRefinementEnabled = llmRefinementEnabled,
        llmModelId = llmModelId,
        targetLanguageCode = targetLanguageCode,
        translationMode = translationMode.name,
        externalAudioConsent = externalAudioConsent,
        refinementFallbackUsed = refinementFallbackUsed,
        refinementWarning = refinementWarning,
        noSpeechDetected = noSpeechDetected,
        lastExportUri = lastExportUri,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
    )

    private fun CaptionCueEntity.toDomain(json: Json): CaptionCue = CaptionCue(
        cueId = cueId,
        orderIndex = orderIndex,
        startMs = startMs,
        endMs = endMs,
        text = text,
        isUserEdited = isUserEdited,
        wordTimings = wordTimingsJson?.let { raw ->
            runCatching { json.decodeFromString(ListSerializer(WordToken.serializer()), raw) }.getOrDefault(emptyList())
        }.orEmpty(),
        highlightedWordIndices = highlightedWordsJson?.let { raw ->
            runCatching { json.decodeFromString(ListSerializer(Int.serializer()), raw) }.getOrDefault(emptyList())
        }.orEmpty(),
    )

    private fun CaptionStyleEntity.toDomain(): CaptionStyle = CaptionStyle(
        templateId = templateId,
        fontSizeScale = fontSizeScale,
        textColorArgb = textColorArgb,
        backgroundMode = runCatching { CaptionBackgroundMode.valueOf(backgroundMode) }
            .getOrDefault(CaptionBackgroundMode.SEMI_TRANSPARENT_BOX),
        backgroundColorArgb = backgroundColorArgb,
        verticalPosition = runCatching { CaptionVerticalPosition.valueOf(verticalPosition) }
            .getOrDefault(CaptionVerticalPosition.BOTTOM),
        horizontalAlign = runCatching { CaptionHorizontalAlign.valueOf(horizontalAlign) }
            .getOrDefault(CaptionHorizontalAlign.CENTER),
        fontFamily = CaptionFontFamily.fromStored(fontFamily),
        strokeEnabled = strokeEnabled,
        strokeColorArgb = strokeColorArgb,
        strokeWidthFraction = strokeWidthFraction,
        shadowEnabled = shadowEnabled,
        showSocialSafeZones = showSocialSafeZones,
        highlightColorArgb = highlightColorArgb,
        highlightBold = highlightBold,
        highlightScale = highlightScale,
    )

    private fun CaptionStyle.toEntity(projectId: String): CaptionStyleEntity = CaptionStyleEntity(
        projectId = projectId,
        templateId = templateId,
        fontSizeScale = fontSizeScale,
        textColorArgb = textColorArgb,
        backgroundMode = backgroundMode.name,
        backgroundColorArgb = backgroundColorArgb,
        verticalPosition = verticalPosition.name,
        horizontalAlign = horizontalAlign.name,
        fontFamily = fontFamily.name,
        strokeEnabled = strokeEnabled,
        strokeColorArgb = strokeColorArgb,
        strokeWidthFraction = strokeWidthFraction,
        shadowEnabled = shadowEnabled,
        showSocialSafeZones = showSocialSafeZones,
        highlightColorArgb = highlightColorArgb,
        highlightBold = highlightBold,
        highlightScale = highlightScale,
    )
}
