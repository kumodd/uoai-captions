package com.uoai.captions.feature.processing

import com.uoai.captions.core.database.ProjectRepository
import com.uoai.captions.core.database.StoredAsrCheckpoint
import com.uoai.captions.core.database.StoredRefinementCheckpoint
import com.uoai.captions.core.media.AudioChunker
import com.uoai.captions.core.media.CacheManager
import com.uoai.captions.core.media.ExtractedAudioResult
import com.uoai.captions.core.media.StreamingAudioExtractor
import com.uoai.captions.core.model.AsrSegment
import com.uoai.captions.core.model.AudioChunkDescriptor
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.CaptionProject
import com.uoai.captions.core.model.CaptionStyle
import com.uoai.captions.core.model.JobStage
import com.uoai.captions.core.model.ProviderPreflightSnapshot
import com.uoai.captions.core.model.ProviderReadinessStatus
import com.uoai.captions.core.model.RawAsrChunkResult
import com.uoai.captions.core.model.TimestampGranularity
import com.uoai.captions.core.model.UoaiAudioStatusInfo
import com.uoai.captions.core.model.UoaiCapabilitiesInfo
import com.uoai.captions.core.model.UoaiHealthInfo
import com.uoai.captions.core.model.UoaiLlmModelInfo
import com.uoai.captions.core.uoai.AsrDataSource
import com.uoai.captions.core.uoai.CancellationCoordinator
import com.uoai.captions.core.uoai.ChatCompletionOutput
import com.uoai.captions.core.uoai.ProviderPreflightChecker
import com.uoai.captions.core.uoai.UoaiControlClient
import com.uoai.captions.core.uoai.UoaiSingleFlightExecutor
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CaptionPipelineOrchestratorTest {

    @Test
    fun `resumes from existing Room ASR checkpoint without repeating chunk 0 and refines with Gemma 4`() = runBlocking {
        val repo = FakeProjectRepository()
        val projectId = "proj-resume-1"
        repo.upsertProject(
            CaptionProject(
                projectId = projectId,
                sourceUri = "content://video/1",
                fileName = "demo.mp4",
                fileSizeBytes = 10_000_000L,
                durationMs = 100_000L,
                widthPx = 1920,
                heightPx = 1080,
                jobStage = JobStage.CHUNKING_AND_TRANSCRIBING,
                llmRefinementEnabled = true,
            ),
        )
        // Simulate process death after chunk 0 was already checkpointed
        repo.saveAsrCheckpoint(
            projectId,
            StoredAsrCheckpoint(
                chunkIndex = 0,
                offsetMs = 0L,
                durationMs = 50_000L,
                overlapPrefixMs = 0L,
                granularity = TimestampGranularity.SEGMENT,
                segments = listOf(AsrSegment(0, 1_000L, 4_000L, "welcome to jemma four")),
                rawText = "welcome to jemma four",
                completedAtMs = 1L,
            ),
        )

        val preflight = mockk<ProviderPreflightChecker>()
        coEvery { preflight.runPreflight() } returns readySnapshot()

        val control = mockk<UoaiControlClient>(relaxed = true)
        coEvery {
            control.chatCompletion(any(), any(), any(), any(), any(), any(), any())
        } returns ChatCompletionOutput(
            content = """[{"id":0,"text":"Welcome to Gemma 4."},{"id":1,"text":"Running offline via UOAI."}]""",
            requestId = "chatcmpl-1",
        )

        val asr = mockk<AsrDataSource>()
        coEvery { asr.transcribeChunk(match { it.chunkIndex == 1 }, any(), any(), any()) } returns RawAsrChunkResult(
            requestId = "asr-1",
            text = "running offline via uoai",
            segments = listOf(AsrSegment(0, 1_000L, 4_000L, "running offline via uoai")),
        )

        val tempDir = Files.createTempDirectory("orch_test").toFile()
        try {
            val wavFile = File(tempDir, "extracted.wav").apply { writeBytes(ByteArray(100)) }
            val cache = mockk<CacheManager>(relaxed = true)
            every { cache.availableStorageBytes() } returns 5_000_000_000L
            every { cache.extractedAudioFile(projectId) } returns wavFile
            every { cache.jobDir(projectId) } returns tempDir

            val extractor = mockk<StreamingAudioExtractor>()
            coEvery { extractor.extractToWav(any(), any(), any(), any(), any(), any()) } returns ExtractedAudioResult(wavFile, 16_000, 1, 100_000L, 3_200_000L)

            val chunker = mockk<AudioChunker>()
            every { chunker.chunkWavFile(any(), any(), any(), any(), any()) } returns listOf(
                AudioChunkDescriptor(0, "c0.wav", 0L, 50_000L, 0L),
                AudioChunkDescriptor(1, "c1.wav", 49_000L, 51_000L, 1_000L),
            )

            val sfe = UoaiSingleFlightExecutor()
            val orchestrator = CaptionPipelineOrchestrator(
                projectRepository = repo,
                preflightChecker = preflight,
                controlClient = control,
                asrDataSource = asr,
                singleFlightExecutor = sfe,
                cancellationCoordinator = CancellationCoordinator(sfe, control),
                audioExtractor = extractor,
                audioChunker = chunker,
                cacheManager = cache,
            )

            orchestrator.startOrResumePipeline(projectId)
            waitUntil { repo.getProject(projectId)?.jobStage == JobStage.READY_FOR_EDITING }

            // Chunk 0 was NOT re-transcribed! Only chunk 1 called ASR!
            coVerify(exactly = 0) { asr.transcribeChunk(match { it.chunkIndex == 0 }, any(), any(), any()) }
            coVerify(exactly = 1) { asr.transcribeChunk(match { it.chunkIndex == 1 }, any(), any(), any()) }

            val cues = repo.getCues(projectId)
            assertEquals(2, cues.size)
            assertEquals("Welcome to Gemma 4.", cues[0].text)
            assertEquals("Running offline via UOAI.", cues[1].text)
            assertFalse(repo.getProject(projectId)!!.refinementFallbackUsed)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `falls back to raw ASR when Gemma 4 returns malformed JSON and preserves manual edits on retry`() = runBlocking {
        val repo = FakeProjectRepository()
        val projectId = "proj-fallback"
        repo.upsertProject(
            CaptionProject(
                projectId = projectId,
                sourceUri = "content://video/2",
                fileName = "talk.mp4",
                fileSizeBytes = 5_000_000L,
                durationMs = 20_000L,
                widthPx = 1080,
                heightPx = 1920,
                llmRefinementEnabled = true,
            ),
        )

        val preflight = mockk<ProviderPreflightChecker>()
        coEvery { preflight.runPreflight() } returns readySnapshot()

        val control = mockk<UoaiControlClient>(relaxed = true)
        coEvery {
            control.chatCompletion(any(), any(), any(), any(), any(), any(), any())
        } returns ChatCompletionOutput("NOT VALID JSON", "chatcmpl-bad")

        val asr = mockk<AsrDataSource>()
        coEvery { asr.transcribeChunk(any(), any(), any(), any()) } returns RawAsrChunkResult(
            text = "raw spoken text",
            segments = listOf(
                AsrSegment(0, 0L, 3_000L, "raw segment zero"),
                AsrSegment(1, 3_500L, 7_000L, "raw segment one"),
            ),
        )

        val tempDir = Files.createTempDirectory("orch_fb_test").toFile()
        try {
            val wavFile = File(tempDir, "extracted.wav").apply { writeBytes(ByteArray(100)) }
            val cache = mockk<CacheManager>(relaxed = true)
            every { cache.availableStorageBytes() } returns 5_000_000_000L
            every { cache.extractedAudioFile(projectId) } returns wavFile
            every { cache.jobDir(projectId) } returns tempDir

            val extractor = mockk<StreamingAudioExtractor>()
            val chunker = mockk<AudioChunker>()
            every { chunker.chunkWavFile(any(), any(), any(), any(), any()) } returns listOf(
                AudioChunkDescriptor(0, "c0.wav", 0L, 20_000L, 0L),
            )

            val sfe = UoaiSingleFlightExecutor()
            val orchestrator = CaptionPipelineOrchestrator(
                repo, preflight, control, asr, sfe, CancellationCoordinator(sfe, control), extractor, chunker, cache,
            )

            orchestrator.startOrResumePipeline(projectId)
            waitUntil { repo.getProject(projectId)?.jobStage == JobStage.READY_FOR_EDITING }

            assertTrue(repo.getProject(projectId)!!.refinementFallbackUsed)
            val initialCues = repo.getCues(projectId)
            assertEquals("raw segment zero", initialCues[0].text)

            // User manually edits cue 0
            repo.replaceCues(
                projectId,
                listOf(
                    initialCues[0].copy(text = "My Custom Manual Edit", isUserEdited = true),
                    initialCues[1],
                ),
            )

            // Now Gemma 4 succeeds on Retry Refinement
            coEvery {
                control.chatCompletion(any(), any(), any(), any(), any(), any(), any())
            } returns ChatCompletionOutput(
                """[{"id":0,"text":"Refined zero."},{"id":1,"text":"Refined one."}]""",
                "chatcmpl-ok",
            )
            val retryResult = orchestrator.retryRefinementFromCheckpoints(projectId)
            assertTrue(retryResult.getOrThrow())

            val afterRetry = repo.getCues(projectId)
            // Manual edit on cue 0 was preserved; cue 1 received Gemma 4 refinement!
            assertEquals("My Custom Manual Edit", afterRetry[0].text)
            assertEquals("Refined one.", afterRetry[1].text)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `pauses at AWAITING_EXTERNAL_AUDIO_CONSENT when external audio provider active without consent`() = runBlocking {
        val repo = FakeProjectRepository()
        val projectId = "proj-ext"
        repo.upsertProject(
            CaptionProject(
                projectId = projectId,
                sourceUri = "content://video/3",
                fileName = "secret.mp4",
                fileSizeBytes = 1_000_000L,
                durationMs = 10_000L,
                widthPx = 1920,
                heightPx = 1080,
                externalAudioConsent = false,
            ),
        )

        val preflight = mockk<ProviderPreflightChecker>()
        coEvery { preflight.runPreflight() } returns ProviderPreflightSnapshot(
            providerInstalled = true,
            isRegistered = true,
            readinessStatus = ProviderReadinessStatus.EXTERNAL_AUDIO_PROVIDER_ACTIVE,
            statusDetail = "External active",
            isExternalAudioActive = true,
            activeAudioProviderName = "Gemini Cloud",
        )

        val sfe = UoaiSingleFlightExecutor()
        val control = mockk<UoaiControlClient>(relaxed = true)
        val orchestrator = CaptionPipelineOrchestrator(
            repo, preflight, control, mockk(relaxed = true), sfe, CancellationCoordinator(sfe, control),
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
        )

        orchestrator.startOrResumePipeline(projectId)
        waitUntil { repo.getProject(projectId)?.jobStage == JobStage.AWAITING_EXTERNAL_AUDIO_CONSENT }
        assertEquals(JobStage.AWAITING_EXTERNAL_AUDIO_CONSENT, repo.getProject(projectId)?.jobStage)
    }

    private suspend fun waitUntil(timeoutMs: Long = 3_000L, predicate: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(25L)
        }
        error("Timed out waiting for condition")
    }

    private fun readySnapshot() = ProviderPreflightSnapshot(
        providerInstalled = true,
        isRegistered = true,
        health = UoaiHealthInfo("ok", "READY", modelLoaded = true),
        llmModels = listOf(UoaiLlmModelInfo("gemma-4-e2b", ready = true, contextWindow = 32_768)),
        capabilities = UoaiCapabilitiesInfo(contextWindowTokens = 32_768, maxTokensLimit = 32_768, defaultMaxTokens = 2_048),
        audioStatus = UoaiAudioStatusInfo("READY", modelLoaded = false, activeModelId = "gemma-4-e2b", activeProfile = "gemma4", gemma4AudioReady = true, preferredProvider = "gemma4"),
        readinessStatus = ProviderReadinessStatus.LOCAL_AI_READY,
        statusDetail = "Ready",
    )
}

private class FakeProjectRepository : ProjectRepository {
    private val projects = MutableStateFlow<Map<String, CaptionProject>>(emptyMap())
    private val asrCheckpoints = mutableMapOf<String, MutableList<StoredAsrCheckpoint>>()
    private val refCheckpoints = mutableMapOf<String, MutableList<StoredRefinementCheckpoint>>()
    private val cues = MutableStateFlow<Map<String, List<CaptionCue>>>(emptyMap())
    private val styles = MutableStateFlow<Map<String, CaptionStyle>>(emptyMap())

    override fun observeRecentProjects(): Flow<List<CaptionProject>> = projects.map { it.values.toList() }
    override fun observeProject(projectId: String): Flow<CaptionProject?> = projects.map { it[projectId] }
    override suspend fun getProject(projectId: String): CaptionProject? = projects.value[projectId]
    override suspend fun upsertProject(project: CaptionProject) {
        projects.value = projects.value + (project.projectId to project)
    }
    override suspend fun updateJobStage(projectId: String, stage: JobStage) {
        val cur = projects.value[projectId] ?: return
        projects.value = projects.value + (projectId to cur.copy(jobStage = stage))
    }
    override suspend fun updatePipelineOutcomes(projectId: String, fallbackUsed: Boolean, warning: String?, noSpeechDetected: Boolean) {
        val cur = projects.value[projectId] ?: return
        projects.value = projects.value + (projectId to cur.copy(refinementFallbackUsed = fallbackUsed, refinementWarning = warning, noSpeechDetected = noSpeechDetected))
    }
    override suspend fun updateExportResult(projectId: String, exportUri: String?, stage: JobStage) {
        val cur = projects.value[projectId] ?: return
        projects.value = projects.value + (projectId to cur.copy(lastExportUri = exportUri, jobStage = stage))
    }
    override suspend fun deleteProject(projectId: String) {
        projects.value = projects.value - projectId
    }
    override suspend fun saveAsrCheckpoint(projectId: String, checkpoint: StoredAsrCheckpoint) {
        val list = asrCheckpoints.getOrPut(projectId) { mutableListOf() }
        list.removeAll { it.chunkIndex == checkpoint.chunkIndex }
        list += checkpoint
    }
    override suspend fun getAsrCheckpoints(projectId: String): List<StoredAsrCheckpoint> =
        asrCheckpoints[projectId]?.sortedBy { it.chunkIndex }.orEmpty()
    override suspend fun clearAsrCheckpoints(projectId: String) {
        asrCheckpoints.remove(projectId)
    }
    override suspend fun saveRefinementCheckpoint(projectId: String, checkpoint: StoredRefinementCheckpoint) {
        val list = refCheckpoints.getOrPut(projectId) { mutableListOf() }
        list.removeAll { it.windowIndex == checkpoint.windowIndex }
        list += checkpoint
    }
    override suspend fun getRefinementCheckpoints(projectId: String): List<StoredRefinementCheckpoint> =
        refCheckpoints[projectId]?.sortedBy { it.windowIndex }.orEmpty()
    override suspend fun clearRefinementCheckpoints(projectId: String) {
        refCheckpoints.remove(projectId)
    }
    override fun observeCues(projectId: String): Flow<List<CaptionCue>> = cues.map { it[projectId].orEmpty() }
    override suspend fun getCues(projectId: String): List<CaptionCue> = cues.value[projectId].orEmpty()
    override suspend fun replaceCues(projectId: String, cues: List<CaptionCue>) {
        this.cues.value = this.cues.value + (projectId to cues)
    }
    override fun observeStyle(projectId: String): Flow<CaptionStyle> = styles.map { it[projectId] ?: CaptionStyle() }
    override suspend fun getStyle(projectId: String): CaptionStyle = styles.value[projectId] ?: CaptionStyle()
    override suspend fun saveStyle(projectId: String, style: CaptionStyle) {
        styles.value = styles.value + (projectId to style)
    }
}
