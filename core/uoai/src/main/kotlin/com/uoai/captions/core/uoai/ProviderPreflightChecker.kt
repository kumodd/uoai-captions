package com.uoai.captions.core.uoai

import com.uoai.captions.core.model.ProviderPreflightSnapshot
import com.uoai.captions.core.model.ProviderReadinessStatus
import com.uoai.captions.core.model.UoaiAudioModelInfo
import com.uoai.captions.core.model.UoaiAudioProviderInfo
import com.uoai.captions.core.model.UoaiAudioStatusInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Executes the mandatory 4-step UOAI preflight readiness check (BRD §9 / System Design §3.3):
 *  1. Package installation & registration check
 *  2. GET /v1/health (unauthenticated)
 *  3. GET /v1/models + GET /v1/capabilities (resolves health NOT_INSTALLED vs installed-but-unloaded edge case,
 *     and clears stale credentials on 401 invalid_token)
 *  4. GET /v1/audio/status + /v1/audio/providers + /v1/audio/models (detects local ASR readiness & external routing)
 */
@Singleton
class ProviderPreflightChecker @Inject constructor(
    private val controlClient: UoaiControlClient,
    private val asrDataSource: AsrDataSource,
) {
    suspend fun runPreflight(): ProviderPreflightSnapshot = withContext(Dispatchers.IO) {
        if (!controlClient.isProviderInstalled()) {
            return@withContext ProviderPreflightSnapshot(
                providerInstalled = false,
                isRegistered = false,
                readinessStatus = ProviderReadinessStatus.PROVIDER_NOT_INSTALLED,
                statusDetail = "Universal Offline AI Provider (com.uoai.provider) is not installed.",
            )
        }

        // Step 1: Unauthenticated liveness check via GET /v1/health
        val health = try {
            controlClient.getHealth()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (!controlClient.isRegistered()) {
                return@withContext ProviderPreflightSnapshot(
                    providerInstalled = true,
                    isRegistered = false,
                    readinessStatus = ProviderReadinessStatus.PROVIDER_STOPPED,
                    statusDetail = "UOAI API service is stopped. Open UOAI, tap Start API, then connect.",
                )
            }
            return@withContext ProviderPreflightSnapshot(
                providerInstalled = true,
                isRegistered = true,
                clientId = controlClient.getClientId(),
                readinessStatus = ProviderReadinessStatus.PROVIDER_STOPPED,
                statusDetail = CentralErrorMapper.map(e).message,
            )
        }

        if (!controlClient.isRegistered()) {
            return@withContext ProviderPreflightSnapshot(
                providerInstalled = true,
                isRegistered = false,
                health = health,
                readinessStatus = ProviderReadinessStatus.REGISTRATION_REQUIRED,
                statusDetail = "Tap Connect Local AI to authorize UOAI Captions with OS-verified registration.",
            )
        }

        // Step 2 & 3: Authenticated /v1/models and /v1/capabilities
        val models = try {
            controlClient.getModels()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (CentralErrorMapper.isUnauthorized(e)) {
                controlClient.clearCredentials()
                return@withContext ProviderPreflightSnapshot(
                    providerInstalled = true,
                    isRegistered = false,
                    health = health,
                    readinessStatus = ProviderReadinessStatus.REGISTRATION_REQUIRED,
                    statusDetail = "Your UOAI authorization token was invalidated. Tap Connect Local AI to re-register.",
                )
            }
            return@withContext ProviderPreflightSnapshot(
                providerInstalled = true,
                isRegistered = true,
                clientId = controlClient.getClientId(),
                health = health,
                readinessStatus = ProviderReadinessStatus.PROVIDER_STOPPED,
                statusDetail = CentralErrorMapper.map(e).message,
            )
        }

        val capabilities = try {
            controlClient.getCapabilities()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (CentralErrorMapper.isUnauthorized(e)) {
                controlClient.clearCredentials()
                return@withContext ProviderPreflightSnapshot(
                    providerInstalled = true,
                    isRegistered = false,
                    health = health,
                    readinessStatus = ProviderReadinessStatus.REGISTRATION_REQUIRED,
                    statusDetail = "Your UOAI token expired. Tap Connect Local AI to re-register.",
                )
            }
            null
        }

        // Step 4: Audio readiness, models, and local vs external provider routing
        val audioStatus: UoaiAudioStatusInfo? = runCatching { asrDataSource.getAudioStatus() }.getOrNull()
        val audioProviders: List<UoaiAudioProviderInfo> = runCatching { asrDataSource.getAudioProviders() }.getOrDefault(emptyList())
        val audioModels: List<UoaiAudioModelInfo> = runCatching { asrDataSource.getAudioModels() }.getOrDefault(emptyList())

        val preferredProviderId = audioStatus?.preferredProvider
        val preferredProviderObj = audioProviders.firstOrNull { it.id == preferredProviderId }
        val isExternalPreferred = when {
            preferredProviderObj != null -> preferredProviderObj.isExternal
            preferredProviderId != null && preferredProviderId !in setOf("gemma4", "whisper", "cactus", "auto", "") -> true
            else -> false
        }
        val activeProviderName = preferredProviderObj?.name ?: preferredProviderId ?: "gemma4"

        // Cross-check /v1/health with /v1/models (confirmed BRD §9 edge case):
        // health.model_state may be "NOT_INSTALLED" when weights exist on disk with ready=false in /v1/models.
        val hasInstalledLlm = models.isNotEmpty()
        val hasReadyLlm = health.modelLoaded || models.any { it.ready }
        val hasReadyLocalAudio = audioStatus?.isLocalAudioReady == true ||
            audioProviders.any { it.builtin && it.ready } ||
            audioModels.any { it.loaded }
        val hasInstalledLocalAudio = audioModels.any { it.installed } || hasInstalledLlm

        val (status, detail) = when {
            isExternalPreferred -> ProviderReadinessStatus.EXTERNAL_AUDIO_PROVIDER_ACTIVE to
                "External audio provider '$activeProviderName' is active in UOAI. Explicit confirmation required before processing."

            !hasInstalledLlm && !hasInstalledLocalAudio -> ProviderReadinessStatus.MODEL_NOT_INSTALLED to
                "No Gemma 4 or local ASR model is installed in UOAI. Open UOAI to download a model."

            !hasReadyLlm && !hasReadyLocalAudio && health.modelState.equals("LOADING", ignoreCase = true) ->
                ProviderReadinessStatus.MODEL_NOT_LOADED to
                    "Model is currently loading into memory in UOAI. Wait a moment and retry."

            !hasReadyLlm && hasInstalledLlm && !hasReadyLocalAudio ->
                ProviderReadinessStatus.MODEL_NOT_LOADED to
                    "Model '${models.first().id}' is installed on disk but not loaded into RAM. Open UOAI to load it."

            !hasReadyLocalAudio -> ProviderReadinessStatus.LOCAL_AUDIO_NOT_READY to
                "Gemma 4 audio encoder or a local Whisper/Cactus ASR model is not ready yet. Open UOAI or load an ASR engine."

            else -> {
                val llmLabel = models.firstOrNull { it.ready }?.id ?: models.firstOrNull()?.id ?: "Local ASR"
                val ctxTokens = capabilities?.contextWindowTokens ?: 0
                ProviderReadinessStatus.LOCAL_AI_READY to
                    "100% On-Device Ready · Audio: $activeProviderName · LLM: $llmLabel" +
                    if (ctxTokens > 0) " (${ctxTokens / 1024}K ctx)" else ""
            }
        }

        ProviderPreflightSnapshot(
            providerInstalled = true,
            isRegistered = true,
            clientId = controlClient.getClientId(),
            health = health,
            llmModels = models,
            capabilities = capabilities,
            audioStatus = audioStatus,
            audioModels = audioModels,
            audioProviders = audioProviders,
            readinessStatus = status,
            statusDetail = detail,
            isExternalAudioActive = isExternalPreferred,
            activeAudioProviderName = activeProviderName,
            activeAudioProviderId = preferredProviderId,
        )
    }
}
