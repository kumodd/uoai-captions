package com.uoai.captions.core.uoai

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single-flight inference governor enforcing sequential execution against UOAI's
 * single-worker scheduler (concurrent_generations = 1) with bounded retry backoff
 * on HTTP 429 / transient 503 and live active-request tracking for cancellation.
 */
@Singleton
class UoaiSingleFlightExecutor @Inject constructor() {

    private val mutex = Mutex()
    private val activeRequestIdRef = AtomicReference<String?>(null)
    private val activeCancelHookRef = AtomicReference<Runnable?>(null)

    val currentRequestId: String?
        get() = activeRequestIdRef.get()

    fun registerRequestId(requestId: String?) {
        if (!requestId.isNullOrBlank()) {
            activeRequestIdRef.set(requestId)
        }
    }

    fun registerCancelHook(hook: Runnable?) {
        activeCancelHookRef.set(hook)
    }

    fun triggerLocalTransportCancel(): String? {
        activeCancelHookRef.getAndSet(null)?.run()
        return activeRequestIdRef.get()
    }

    suspend fun <T> execute(
        retryDelaysMs: List<Long> = DEFAULT_RETRY_DELAYS_MS,
        onUnauthorized: () -> Unit = {},
        block: suspend (registerRequestId: (String) -> Unit, cancelRegistrar: TransportCancelRegistrar) -> T,
    ): T = mutex.withLock {
        var attempt = 0
        while (true) {
            activeRequestIdRef.set(null)
            activeCancelHookRef.set(null)
            try {
                return block(
                    { id -> registerRequestId(id) },
                    TransportCancelRegistrar { hook -> registerCancelHook(hook) },
                )
            } catch (t: Throwable) {
                if (CentralErrorMapper.isUnauthorized(t)) {
                    onUnauthorized()
                    throw t
                }
                if (CentralErrorMapper.isCancellation(t)) {
                    throw t
                }
                if (CentralErrorMapper.isRetryableQueueOrLoadingError(t) && attempt < retryDelaysMs.size) {
                    val waitMs = retryDelaysMs[attempt]
                    attempt++
                    delay(waitMs)
                } else {
                    throw t
                }
            } finally {
                activeCancelHookRef.set(null)
                activeRequestIdRef.set(null)
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }

    companion object {
        val DEFAULT_RETRY_DELAYS_MS = listOf(2_000L, 3_500L, 5_000L)
    }
}
