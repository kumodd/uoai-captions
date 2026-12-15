package com.uoai.captions.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val projectId: String,
    val sourceUri: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val widthPx: Int,
    val heightPx: Int,
    val rotationDegrees: Int,
    val fps: Float,
    val containerMimeType: String,
    val videoCodec: String?,
    val audioCodec: String?,
    val thumbnailPath: String?,
    val jobStage: String,
    val asrProviderId: String,
    val asrModelId: String,
    val language: String,
    val script: String,
    val llmRefinementEnabled: Boolean,
    val llmModelId: String,
    val targetLanguageCode: String? = null,
    val translationMode: String = "REPLACE",
    val externalAudioConsent: Boolean,
    val refinementFallbackUsed: Boolean,
    val refinementWarning: String?,
    val noSpeechDetected: Boolean,
    val lastExportUri: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Entity(
    tableName = "asr_checkpoints",
    primaryKeys = ["projectId", "chunkIndex"],
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["projectId"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("projectId")],
)
data class RawAsrCheckpointEntity(
    val projectId: String,
    val chunkIndex: Int,
    val offsetMs: Long,
    val durationMs: Long,
    val overlapPrefixMs: Long,
    val timestampGranularity: String,
    val rawSegmentsJson: String,
    val rawText: String,
    val completedAtMs: Long,
)

@Entity(
    tableName = "refinement_checkpoints",
    primaryKeys = ["projectId", "windowIndex"],
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["projectId"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("projectId")],
)
data class RefinementCheckpointEntity(
    val projectId: String,
    val windowIndex: Int,
    val refinedSegmentsJson: String,
    val glossarySnapshotJson: String,
    val validationStatus: String,
    val fallbackUsed: Boolean,
    val completedAtMs: Long,
)

@Entity(
    tableName = "caption_cues",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["projectId"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("projectId"), Index(value = ["projectId", "orderIndex"])],
)
data class CaptionCueEntity(
    @PrimaryKey val cueId: String,
    val projectId: String,
    val orderIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val isUserEdited: Boolean,
    val wordTimingsJson: String?,
    val highlightedWordsJson: String? = null,
)

@Entity(
    tableName = "caption_styles",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["projectId"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class CaptionStyleEntity(
    @PrimaryKey val projectId: String,
    val templateId: String = "CLASSIC_STUDIO",
    val fontSizeScale: Float,
    val textColorArgb: Long,
    val backgroundMode: String,
    val backgroundColorArgb: Long,
    val verticalPosition: String,
    val horizontalAlign: String,
    val fontFamily: String,
    val strokeEnabled: Boolean,
    val strokeColorArgb: Long,
    val strokeWidthFraction: Float,
    val shadowEnabled: Boolean,
    val showSocialSafeZones: Boolean,
    val highlightColorArgb: Long = 0xFFFACC15L,
    val highlightBold: Boolean = true,
    val highlightScale: Float = 1.06f,
)
