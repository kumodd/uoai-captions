package com.uoai.captions.core.caption

interface CaptionRefinementRetrier {
    suspend fun retryRefinementFromCheckpoints(projectId: String): Result<Boolean>
}
