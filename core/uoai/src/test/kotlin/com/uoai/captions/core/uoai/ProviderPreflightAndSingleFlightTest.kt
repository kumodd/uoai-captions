package com.uoai.captions.core.uoai

import com.uoai.captions.core.model.ProviderReadinessStatus
import com.uoai.captions.core.model.UoaiAudioProviderInfo
import com.uoai.captions.core.model.UoaiAudioStatusInfo
import com.uoai.captions.core.model.UoaiCapabilitiesInfo
import com.uoai.captions.core.model.UoaiHealthInfo
import com.uoai.captions.core.model.UoaiLlmModelInfo
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ProviderPreflightAndSingleFlightTest {

    @Test
    fun `distinguishes installed-but-unloaded model when health reports NOT_INSTALLED`() = runTest {
        val control = mockk<UoaiControlClient>(relaxed = true)
        val asr = mockk<AsrDataSource>(relaxed = true)

        every { control.isProviderInstalled() } returns true
        every { control.isRegistered() } returns true
        every { control.getClientId() } returns "cid-1"
        // Confirmed BRD §9 edge case: /v1/health says NOT_INSTALLED while /v1/models has ready=false
        coEvery { control.getHealth() } returns UoaiHealthInfo("degraded", "NOT_INSTALLED", modelLoaded = false)
        coEvery { control.getModels() } returns listOf(UoaiLlmModelInfo(id = "gemma-4-e2b", ready = false))
        coEvery { control.getCapabilities() } returns UoaiCapabilitiesInfo()
        coEvery { asr.getAudioStatus() } returns UoaiAudioStatusInfo("UNLOADED", modelLoaded = false, activeModelId = "", activeProfile = "", gemma4AudioReady = false)
        coEvery { asr.getAudioProviders() } returns emptyList()
        coEvery { asr.getAudioModels() } returns emptyList()

        val checker = ProviderPreflightChecker(control, asr)
        val snap = checker.runPreflight()

        assertEquals(ProviderReadinessStatus.MODEL_NOT_LOADED, snap.readinessStatus)
        assertTrue(snap.statusDetail.contains("not loaded", ignoreCase = true))
    }

    @Test
    fun `detects external audio provider routing and clears token on 401`() = runTest {
        val control = mockk<UoaiControlClient>(relaxed = true)
        val asr = mockk<AsrDataSource>(relaxed = true)

        every { control.isProviderInstalled() } returns true
        every { control.isRegistered() } returns true
        coEvery { control.getHealth() } returns UoaiHealthInfo("ok", "READY", modelLoaded = true)
        coEvery { control.getModels() } returns listOf(UoaiLlmModelInfo("gemma-4-e2b", ready = true))
        coEvery { control.getCapabilities() } returns UoaiCapabilitiesInfo(contextWindowTokens = 32_768)
        coEvery { asr.getAudioStatus() } returns UoaiAudioStatusInfo(
            state = "READY",
            modelLoaded = false,
            activeModelId = "remote-model",
            activeProfile = "remote",
            gemma4AudioReady = false,
            preferredProvider = "gemini-cloud",
            externalProvidersCount = 1,
        )
        coEvery { asr.getAudioProviders() } returns listOf(
            UoaiAudioProviderInfo(id = "gemini-cloud", name = "Gemini Cloud", kind = "gemini_multimodal", builtin = false, ready = true),
        )
        coEvery { asr.getAudioModels() } returns emptyList()

        val checker = ProviderPreflightChecker(control, asr)
        val extSnap = checker.runPreflight()
        assertEquals(ProviderReadinessStatus.EXTERNAL_AUDIO_PROVIDER_ACTIVE, extSnap.readinessStatus)
        assertTrue(extSnap.isExternalAudioActive)

        // Now verify HTTP 401 wipes credentials immediately
        coEvery { control.getModels() } throws UoaiHttpException(401, "invalid_token", "Token revoked")
        val unauthSnap = checker.runPreflight()
        assertEquals(ProviderReadinessStatus.REGISTRATION_REQUIRED, unauthSnap.readinessStatus)
        verify(exactly = 1) { control.clearCredentials() }
    }

    @Test
    fun `single-flight executor serializes concurrent requests and retries 429 with bounded backoff`() = runTest {
        val executor = UoaiSingleFlightExecutor()
        val concurrentCount = AtomicInteger(0)
        val peakConcurrent = AtomicInteger(0)

        val jobs = (1..4).map { idx ->
            async {
                executor.execute(retryDelaysMs = listOf(10L, 20L, 30L)) { _, _ ->
                    val now = concurrentCount.incrementAndGet()
                    peakConcurrent.accumulateAndGet(now, ::maxOf)
                    delay(20L)
                    concurrentCount.decrementAndGet()
                    idx
                }
            }
        }
        assertEquals(listOf(1, 2, 3, 4), jobs.awaitAll())
        assertEquals(1, peakConcurrent.get())

        // Retry 429 twice then succeed on 3rd attempt
        var attempts = 0
        val recovered = executor.execute(retryDelaysMs = listOf(1L, 1L, 1L)) { _, _ ->
            attempts++
            if (attempts < 3) throw UoaiHttpException(429, "queue_full", "Queue full")
            "ok"
        }
        assertEquals("ok", recovered)
        assertEquals(3, attempts)
    }

    @Test
    fun `cancellation coordinator triggers local transport cancel and sends POST v1 cancel`() = runTest {
        val executor = UoaiSingleFlightExecutor()
        val control = mockk<UoaiControlClient>(relaxed = true)
        coEvery { control.cancelRequest("asr-cancel-42") } returns true

        var localCancelled = false
        executor.registerRequestId("asr-cancel-42")
        executor.registerCancelHook(Runnable { localCancelled = true })

        val coordinator = CancellationCoordinator(executor, control)
        val cancelled = coordinator.cancelActiveRequest()

        assertTrue(localCancelled)
        assertTrue(cancelled)
        coVerify(exactly = 1) { control.cancelRequest("asr-cancel-42") }
    }
}
