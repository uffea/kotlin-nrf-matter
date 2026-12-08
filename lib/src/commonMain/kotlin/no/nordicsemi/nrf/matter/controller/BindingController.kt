package no.nordicsemi.nrf.matter.controller

import no.nordicsemi.nrf.matter.model.DeviceId

interface BindingController {

    suspend fun bind(
        sourceNodeId: DeviceId,
        sourceEndpoint: Int,
        targetNodeId: DeviceId,
        targetEndpoint: Int,
        clusterId: Long,
        /** Node IDs of the fabric's devices; ACL entries of other (removed) nodes may be dropped. */
        knownNodeIds: Set<Long> = emptySet(),
    )
}