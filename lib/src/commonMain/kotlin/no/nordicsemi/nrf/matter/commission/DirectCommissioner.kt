package no.nordicsemi.nrf.matter.commission

import no.nordicsemi.nrf.matter.model.DeviceId

/**
 * Commissions nodes with this app's own Matter controller, without the platform's commissioning
 * flow (Google Play Services on Android). Used for the nRF7120 Hub (Border Router) and for
 * Thread devices that must join the Border Router's Thread network.
 */
interface DirectCommissioner {

    /**
     * Discovers a node that is already connected to the IP network (Wi-Fi, Ethernet, or Thread
     * behind a Border Router) by its setup code (DNS-SD `_matterc._udp`, no Bluetooth LE), and
     * commissions it into this app's fabric with node ID [deviceId] without network credentials.
     */
    suspend fun commissionOnNetwork(deviceId: DeviceId, setupCode: String)

    /**
     * Discovers a Thread device by its setup code over Bluetooth LE, provisions it with the Thread
     * active operational dataset [threadDataset] and commissions it into this app's fabric with
     * node ID [deviceId].
     */
    suspend fun commissionThreadDevice(deviceId: DeviceId, setupCode: String, threadDataset: ByteArray)

    /**
     * Discovers a Wi-Fi device by its setup code over Bluetooth LE, provisions it with the Wi-Fi
     * network [ssid] / [password] and commissions it into this app's fabric with node ID
     * [deviceId]. Used for the nRF7120 Hub.
     */
    suspend fun commissionWiFiDevice(deviceId: DeviceId, setupCode: String, ssid: String, password: String)
}
