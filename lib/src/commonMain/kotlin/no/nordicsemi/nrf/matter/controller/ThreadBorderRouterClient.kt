package no.nordicsemi.nrf.matter.controller

import no.nordicsemi.nrf.matter.model.DeviceId

/**
 * Client of the Thread Border Router Management cluster (0x0452) of a Border Router on this
 * fabric, for example the nRF7120 Hub.
 */
interface ThreadBorderRouterClient {

    /** Active operational dataset (TLVs) of the Border Router's Thread network. */
    suspend fun readActiveDataset(borderRouterId: DeviceId): ByteArray

    /** Border Agent ID (16 bytes) of the Border Router, as in its _meshcop._udp `id` TXT entry. */
    suspend fun readBorderAgentId(borderRouterId: DeviceId): ByteArray

    /**
     * Gives the Border Router the Thread network [dataset] (active operational dataset TLVs) to
     * join: arms the fail-safe, sends SetActiveDatasetRequest and completes the change with
     * CommissioningComplete. Only allowed while the Border Router has no active dataset.
     */
    suspend fun setActiveDataset(borderRouterId: DeviceId, dataset: ByteArray)
}
