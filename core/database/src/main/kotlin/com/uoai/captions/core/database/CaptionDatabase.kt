package com.uoai.captions.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.uoai.captions.core.database.dao.CaptionCueDao
import com.uoai.captions.core.database.dao.CaptionStyleDao
import com.uoai.captions.core.database.dao.CheckpointDao
import com.uoai.captions.core.database.dao.ProjectDao
import com.uoai.captions.core.database.entity.CaptionCueEntity
import com.uoai.captions.core.database.entity.CaptionStyleEntity
import com.uoai.captions.core.database.entity.ProjectEntity
import com.uoai.captions.core.database.entity.RawAsrCheckpointEntity
import com.uoai.captions.core.database.entity.RefinementCheckpointEntity

/**
 * Local app-private Room database for projects, checkpoints, editable cues, and styles.
 * Credentials are strictly excluded and stored only in Android Keystore.
 */
@Database(
    entities = [
        ProjectEntity::class,
        RawAsrCheckpointEntity::class,
        RefinementCheckpointEntity::class,
        CaptionCueEntity::class,
        CaptionStyleEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class CaptionDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun checkpointDao(): CheckpointDao
    abstract fun captionCueDao(): CaptionCueDao
    abstract fun captionStyleDao(): CaptionStyleDao
}
