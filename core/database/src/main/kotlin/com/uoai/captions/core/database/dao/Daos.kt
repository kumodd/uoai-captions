package com.uoai.captions.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.uoai.captions.core.database.entity.CaptionCueEntity
import com.uoai.captions.core.database.entity.CaptionStyleEntity
import com.uoai.captions.core.database.entity.ProjectEntity
import com.uoai.captions.core.database.entity.RawAsrCheckpointEntity
import com.uoai.captions.core.database.entity.RefinementCheckpointEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAtMs DESC")
    fun observeAllProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE projectId = :projectId")
    fun observeProject(projectId: String): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE projectId = :projectId")
    suspend fun getProject(projectId: String): ProjectEntity?

    @Upsert
    suspend fun upsertProject(project: ProjectEntity)

    @Query("UPDATE projects SET jobStage = :stage, updatedAtMs = :updatedAtMs WHERE projectId = :projectId")
    suspend fun updateJobStage(projectId: String, stage: String, updatedAtMs: Long)

    @Query(
        "UPDATE projects SET refinementFallbackUsed = :fallbackUsed, refinementWarning = :warning, " +
            "noSpeechDetected = :noSpeechDetected, updatedAtMs = :updatedAtMs WHERE projectId = :projectId",
    )
    suspend fun updatePipelineOutcomes(
        projectId: String,
        fallbackUsed: Boolean,
        warning: String?,
        noSpeechDetected: Boolean,
        updatedAtMs: Long,
    )

    @Query("UPDATE projects SET lastExportUri = :exportUri, jobStage = :stage, updatedAtMs = :updatedAtMs WHERE projectId = :projectId")
    suspend fun updateExportResult(projectId: String, exportUri: String?, stage: String, updatedAtMs: Long)

    @Query("DELETE FROM projects WHERE projectId = :projectId")
    suspend fun deleteProject(projectId: String)
}

@Dao
interface CheckpointDao {
    @Query("SELECT * FROM asr_checkpoints WHERE projectId = :projectId ORDER BY chunkIndex ASC")
    suspend fun getAsrCheckpoints(projectId: String): List<RawAsrCheckpointEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAsrCheckpoint(checkpoint: RawAsrCheckpointEntity)

    @Query("DELETE FROM asr_checkpoints WHERE projectId = :projectId")
    suspend fun clearAsrCheckpoints(projectId: String)

    @Query("SELECT * FROM refinement_checkpoints WHERE projectId = :projectId ORDER BY windowIndex ASC")
    suspend fun getRefinementCheckpoints(projectId: String): List<RefinementCheckpointEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRefinementCheckpoint(checkpoint: RefinementCheckpointEntity)

    @Query("DELETE FROM refinement_checkpoints WHERE projectId = :projectId")
    suspend fun clearRefinementCheckpoints(projectId: String)
}

@Dao
interface CaptionCueDao {
    @Query("SELECT * FROM caption_cues WHERE projectId = :projectId ORDER BY orderIndex ASC, startMs ASC")
    fun observeCues(projectId: String): Flow<List<CaptionCueEntity>>

    @Query("SELECT * FROM caption_cues WHERE projectId = :projectId ORDER BY orderIndex ASC, startMs ASC")
    suspend fun getCues(projectId: String): List<CaptionCueEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCues(cues: List<CaptionCueEntity>)

    @Query("DELETE FROM caption_cues WHERE projectId = :projectId")
    suspend fun deleteCuesForProject(projectId: String)

    @Transaction
    suspend fun replaceCues(projectId: String, cues: List<CaptionCueEntity>) {
        deleteCuesForProject(projectId)
        if (cues.isNotEmpty()) {
            insertCues(cues)
        }
    }
}

@Dao
interface CaptionStyleDao {
    @Query("SELECT * FROM caption_styles WHERE projectId = :projectId")
    fun observeStyle(projectId: String): Flow<CaptionStyleEntity?>

    @Query("SELECT * FROM caption_styles WHERE projectId = :projectId")
    suspend fun getStyle(projectId: String): CaptionStyleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStyle(style: CaptionStyleEntity)
}
