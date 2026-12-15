package com.uoai.captions.core.uoai

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Two-Plane Real Cancellation Coordinator (BRD §20.2 / System Design §6.2):
 *  - Plane 1 (Local): triggers active OkHttp Call.cancel() and local job cancellation callback.
 *  - Plane 2 (Provider): sends POST /v1/cancel with {"request_id": "..."} on an independent
 *    non-cancellable IO scope so cancellation completes even after the caller coroutine aborts.
 */
@Singleton
class CancellationCoordinator @Inject constructor(
    private val singleFlightExecutor: UoaiSingleFlightExecutor,
    private val controlClient: UoaiControlClient,
) {
    private val cancelScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun cancelActiveRequest(explicitRequestId: String? = null): Boolean {
        val trackedId = singleFlightExecutor.triggerLocalTransportCancel()
        val requestId = explicitRequestId?.takeIf { it.isNotBlank() } ?: trackedId ?: return true
        return withTimeoutOrNull(1_800L) {
            runCatching { controlClient.cancelRequest(requestId) }.getOrDefault(false)
        } ?: false
    }

    fun cancelActiveRequestAsync(explicitRequestId: String? = null) {
        val trackedId = singleFlightExecutor.triggerLocalTransportCancel()
        val requestId = explicitRequestId?.takeIf { it.isNotBlank() } ?: trackedId ?: return
        cancelScope.launch {
            withTimeoutOrNull(1_800L) {
                runCatching { controlClient.cancelRequest(requestId) }
            }
        }
    }
}
