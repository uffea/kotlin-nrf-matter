package no.nordicsemi.nrf.matter.commission

import chip.devicecontroller.NetworkCredentials
import no.nordicsemi.nrf.matter.chip.ChipClient
import no.nordicsemi.nrf.matter.model.DeviceId

internal class AndroidDirectCommissioner(
    private val chipClient: ChipClient,
) : DirectCommissioner {

    override suspend fun commissionOnNetwork(deviceId: DeviceId, setupCode: String) {
        chipClient.awaitPairDeviceWithCode(deviceId, setupCode)
    }

    override suspend fun commissionThreadDevice(
        deviceId: DeviceId,
        setupCode: String,
        threadDataset: ByteArray,
    ) {
        chipClient.awaitPairDeviceWithCode(
            deviceId,
            setupCode,
            NetworkCredentials.forThread(NetworkCredentials.ThreadCredentials(threadDataset)),
        )
    }

    override suspend fun commissionWiFiDevice(
        deviceId: DeviceId,
        setupCode: String,
        ssid: String,
        password: String,
    ) {
        chipClient.awaitPairDeviceWithCode(
            deviceId,
            setupCode,
            NetworkCredentials.forWiFi(NetworkCredentials.WiFiCredentials(ssid, password)),
        )
    }
}
