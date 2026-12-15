package com.uoai.captions.core.database.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.uoai.captions.core.database.CaptionDatabase
import com.uoai.captions.core.database.ProjectRepository
import com.uoai.captions.core.database.RoomProjectRepository
import com.uoai.captions.core.database.dao.CaptionCueDao
import com.uoai.captions.core.database.dao.CaptionStyleDao
import com.uoai.captions.core.database.dao.CheckpointDao
import com.uoai.captions.core.database.dao.ProjectDao
import com.uoai.captions.core.model.CaptionStyle
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE caption_cues ADD COLUMN highlightedWordsJson TEXT")
            db.execSQL("ALTER TABLE caption_styles ADD COLUMN templateId TEXT NOT NULL DEFAULT 'CLASSIC_STUDIO'")
            db.execSQL("ALTER TABLE caption_styles ADD COLUMN highlightColorArgb INTEGER NOT NULL DEFAULT ${CaptionStyle.COLOR_YELLOW}")
            db.execSQL("ALTER TABLE caption_styles ADD COLUMN highlightBold INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE caption_styles ADD COLUMN highlightScale REAL NOT NULL DEFAULT 1.06")
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE projects ADD COLUMN targetLanguageCode TEXT")
            db.execSQL("ALTER TABLE projects ADD COLUMN translationMode TEXT NOT NULL DEFAULT 'REPLACE'")
        }
    }

    @Provides
    @Singleton
    fun provideCaptionDatabase(@ApplicationContext context: Context): CaptionDatabase =
        Room.databaseBuilder(
            context,
            CaptionDatabase::class.java,
            "uoai_captions.db",
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .fallbackToDestructiveMigration(dropAllTables = false)
            .build()

    @Provides
    fun provideProjectDao(db: CaptionDatabase): ProjectDao = db.projectDao()

    @Provides
    fun provideCheckpointDao(db: CaptionDatabase): CheckpointDao = db.checkpointDao()

    @Provides
    fun provideCaptionCueDao(db: CaptionDatabase): CaptionCueDao = db.captionCueDao()

    @Provides
    fun provideCaptionStyleDao(db: CaptionDatabase): CaptionStyleDao = db.captionStyleDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DatabaseBindingsModule {
    @Binds
    @Singleton
    abstract fun bindProjectRepository(impl: RoomProjectRepository): ProjectRepository
}
