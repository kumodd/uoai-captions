package com.uoai.captions.feature.processing

import com.uoai.captions.core.caption.CaptionRefinementRetrier
import com.uoai.captions.core.caption.CaptionTranslator
import com.uoai.captions.core.caption.TranslationOutcome
import com.uoai.captions.core.model.TranslationLanguage
import com.uoai.captions.core.model.TranslationMode
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ProcessingDiModule {

    @Provides
    @Singleton
    fun provideRefinementRetrier(
        orchestrator: CaptionPipelineOrchestrator,
    ): CaptionRefinementRetrier = object : CaptionRefinementRetrier {
        override suspend fun retryRefinementFromCheckpoints(projectId: String): Result<Boolean> =
            orchestrator.retryRefinementFromCheckpoints(projectId)
    }

    @Provides
    @Singleton
    fun provideCaptionTranslator(
        orchestrator: CaptionPipelineOrchestrator,
    ): CaptionTranslator = object : CaptionTranslator {
        override suspend fun translateProjectCaptions(
            projectId: String,
            targetLanguage: TranslationLanguage,
            mode: TranslationMode,
            onProgress: (completedWindows: Int, totalWindows: Int) -> Unit,
        ): Result<TranslationOutcome> =
            orchestrator.translateProjectCaptions(projectId, targetLanguage, mode, onProgress)

        override fun cancelActiveTranslation() {
            orchestrator.cancelActiveTranslation()
        }
    }
}
