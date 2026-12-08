package no.nordicsemi.nrf.matter.chip

import chip.devicecontroller.ChipClusters
import kotlinx.coroutines.suspendCancellableCoroutine
import no.nordicsemi.nrf.matter.controller.ThreadBorderRouterClient
import no.nordicsemi.nrf.matter.logger.NordicLogger
import no.nordicsemi.nrf.matter.model.DeviceId
import java.util.Optional
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Thread Border Router Management cluster on endpoint 1, General Commissioning on endpoint 0. */
internal class ThreadBorderRouterClientImpl(
    private val chipClient: ChipClient,
) : ThreadBorderRouterClient {

    override suspend fun readActiveDataset(borderRouterId: DeviceId): ByteArray =
        withDevice(borderRouterId) { devicePtr ->
            suspendCancellableCoroutine { continuation ->
                ChipClusters.ThreadBorderRouterManagementCluster(devicePtr, TBRM_ENDPOINT)
                    .getActiveDatasetRequest(object :
                        ChipClusters.ThreadBorderRouterManagementCluster.DatasetResponseCallback {
                        override fun onSuccess(dataset: ByteArray) {
                            if (continuation.isActive) continuation.resume(dataset)
                        }

                        override fun onError(error: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                    })
            }
        }

    override suspend fun readBorderAgentId(borderRouterId: DeviceId): ByteArray =
        withDevice(borderRouterId) { devicePtr ->
            suspendCancellableCoroutine { continuation ->
                ChipClusters.ThreadBorderRouterManagementCluster(devicePtr, TBRM_ENDPOINT)
                    .readBorderAgentIDAttribute(object : ChipClusters.OctetStringAttributeCallback {
                        override fun onSuccess(value: ByteArray) {
                            if (continuation.isActive) continuation.resume(value)
                        }

                        override fun onError(error: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                    })
            }
        }

    override suspend fun setActiveDataset(borderRouterId: DeviceId, dataset: ByteArray) =
        withDevice(borderRouterId) { devicePtr ->
            val generalCommissioning = ChipClusters.GeneralCommissioningCluster(devicePtr, ROOT_ENDPOINT)

            suspendCancellableCoroutine { continuation ->
                generalCommissioning.armFailSafe(
                    object : ChipClusters.GeneralCommissioningCluster.ArmFailSafeResponseCallback {
                        override fun onSuccess(errorCode: Int, debugText: String?) {
                            if (!continuation.isActive) return
                            if (errorCode == 0) continuation.resume(Unit)
                            else continuation.resumeWithException(
                                IllegalStateException("ArmFailSafe failed: $errorCode $debugText")
                            )
                        }

                        override fun onError(error: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                    },
                    FAIL_SAFE_SECONDS,
                    0L,
                )
            }
            NordicLogger.info("Setting the Thread network of Border Router ${borderRouterId.stringValue}")

            suspendCancellableCoroutine { continuation ->
                ChipClusters.ThreadBorderRouterManagementCluster(devicePtr, TBRM_ENDPOINT)
                    .setActiveDatasetRequest(
                        object : ChipClusters.DefaultClusterCallback {
                            override fun onSuccess() {
                                if (continuation.isActive) continuation.resume(Unit)
                            }

                            override fun onError(error: Exception) {
                                if (continuation.isActive) continuation.resumeWithException(error)
                            }
                        },
                        dataset,
                        Optional.of(1L),
                        TIMED_INVOKE_MS,
                    )
            }

            suspendCancellableCoroutine { continuation ->
                generalCommissioning.commissioningComplete(
                    object : ChipClusters.GeneralCommissioningCluster.CommissioningCompleteResponseCallback {
                        override fun onSuccess(errorCode: Int, debugText: String?) {
                            if (!continuation.isActive) return
                            if (errorCode == 0) continuation.resume(Unit)
                            else continuation.resumeWithException(
                                IllegalStateException("CommissioningComplete failed: $errorCode $debugText")
                            )
                        }

                        override fun onError(error: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                    })
            }
        }

    private suspend fun <T> withDevice(deviceId: DeviceId, block: suspend (Long) -> T): T {
        val devicePtr = chipClient.getConnectedDevicePointer(deviceId.longValue)
        try {
            return block(devicePtr)
        } finally {
            chipClient.chipDeviceController.releaseConnectedDevicePointer(devicePtr)
        }
    }

    private companion object {
        const val ROOT_ENDPOINT = 0
        const val TBRM_ENDPOINT = 1
        const val FAIL_SAFE_SECONDS = 120
        const val TIMED_INVOKE_MS = 10_000
    }
}
