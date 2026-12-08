package no.nordicsemi.nrf.matter.api

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import no.nordicsemi.nrf.matter.binding.isBindingCapable
import no.nordicsemi.nrf.matter.binding.isBindingSource
import no.nordicsemi.nrf.matter.cluster.LevelControlClusterInfo
import no.nordicsemi.nrf.matter.cluster.OnOffClusterInfo
import no.nordicsemi.nrf.matter.controller.AccessPrivilege
import no.nordicsemi.nrf.matter.logger.NordicLogger
import no.nordicsemi.nrf.matter.model.Device
import no.nordicsemi.nrf.matter.model.DeviceBinding
import no.nordicsemi.nrf.matter.model.DeviceId
import no.nordicsemi.nrf.matter.model.DeviceState
import kotlin.coroutines.cancellation.CancellationException

class Fabric internal constructor(
    val id: FabricId,
    private val dependencies: MatterDependencies,
) {

    private val devicesRepository get() = dependencies.devicesRepository
    private val devicesStateRepository get() = dependencies.devicesStateRepository
    private val deviceInfoProvider get() = dependencies.finaliseCommissioningUseCase
    private val matterDecommissioner get() = dependencies.matterDecommissioner
    private val bindingRepository get() = dependencies.bindingRepository
    private val bindingController get() = dependencies.bindingController
    private val bindingLogsProvider get() = dependencies.bindingLogsProvider
    private val accessController get() = dependencies.accessController
    private val directCommissioner get() = dependencies.directCommissioner

    val devices: Flow<List<Device>>
        get() = devicesRepository.devicesFlow.map { it.devicesList }

    val deviceStates: Flow<List<DeviceState>>
        get() = devicesStateRepository.devicesStateFlow.map { it.devicesStateList }

    suspend fun getDevices(): List<Device> {
        return devicesRepository.getAllDevices().devicesList
    }

    /**
     * Stores a device commissioned into this fabric (for example with the + button).
     *
     * A Thread Border Router managed over Matter (the nRF7120 Hub) becomes a controller of the
     * fabric and is granted access to every other device. Give it a Thread network afterwards
     * with [setHubThreadNetwork] if [hasThreadNetwork] says it has none. Any other device is
     * made operable by the fabric's controllers.
     */
    suspend fun commissionDevice(deviceId: DeviceId): Device {
        val read = deviceInfoProvider.readDevice(deviceId)
        val device = if (read.isThreadBorderRouter) read.copy(isController = true) else read

        devicesRepository.addDevice(device)
        devicesStateRepository.addDeviceState(deviceId, isOnline = true, isOn = false)

        if (device.isController) {
            syncControllerAccess(device.deviceId)
        } else {
            // Let the controllers of this fabric (for example the hub) operate the new device.
            for (controller in getControllers()) {
                grantControllerAccess(controller.deviceId, device.deviceId)
            }
        }

        return device
    }

    /**
     * `true` if the Border Router / hub [borderRouterId] has an active Thread network. A Border
     * Router without one answers GetActiveDatasetRequest with an error (NOT_FOUND).
     */
    suspend fun hasThreadNetwork(borderRouterId: DeviceId): Boolean =
        withContext(dependencies.ioDispatcher) {
            try {
                dependencies.threadBorderRouterClient.readActiveDataset(borderRouterId).isNotEmpty()
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                NordicLogger.info("No active Thread dataset on ${borderRouterId.stringValue}: ${e.message}")
                false
            }
        }

    /**
     * Fabric members that control other nodes, such as the nRF7120 Border Router with a Matter
     * controller. See [commissionController].
     */
    val controllers: Flow<List<Device>>
        get() = devices.map { list -> list.filter { it.isController } }

    suspend fun getControllers(): List<Device> = getDevices().filter { it.isController }

    /**
     * Commissions a controller node that is already on the network (no Bluetooth LE, no network
     * credentials), for example the nRF7120 Border Router, into this fabric. The controller is
     * then granted [privilege] on every device of the fabric, now and when devices are added later,
     * so that it can control them with its own operational credentials.
     *
     * @param setupCode The QR code payload (`MT:...`) or the manual pairing code of the controller.
     * @return The commissioned controller and the result of granting it access to each device.
     */
    suspend fun commissionController(
        setupCode: String,
        privilege: AccessPrivilege = DEFAULT_CONTROLLER_PRIVILEGE,
    ): Pair<Device, List<AccessGrantResult>> = withContext(dependencies.ioDispatcher) {
        val deviceId = nextDeviceId()

        directCommissioner.commissionOnNetwork(deviceId, setupCode.trim())

        val device = deviceInfoProvider.readDevice(deviceId).copy(isController = true)
        devicesRepository.addDevice(device)
        devicesStateRepository.addDeviceState(deviceId, isOnline = true, isOn = false)

        device to syncControllerAccess(deviceId, privilege)
    }

    /**
     * Grants the controller [controllerId] [privilege] on every non-controller device of the
     * fabric. Devices that cannot be reached are reported as failed and can be retried later.
     */
    suspend fun syncControllerAccess(
        controllerId: DeviceId,
        privilege: AccessPrivilege = DEFAULT_CONTROLLER_PRIVILEGE,
    ): List<AccessGrantResult> = withContext(dependencies.ioDispatcher) {
        getDevices()
            .filter { !it.isController && it.deviceId != controllerId }
            .map { device -> grantControllerAccess(controllerId, device.deviceId, privilege) }
    }

    /**
     * Commissions a Thread device over Bluetooth LE with this app's own controller (not the
     * platform's commissioning flow) and provisions it with the Thread network of the Border
     * Router [borderRouterId], read from the Border Router's Thread Border Router Management
     * cluster. The device can then be controlled both from this app and from the Border Router.
     *
     * @param setupCode The QR code payload (`MT:...`) or the manual pairing code of the device.
     */
    suspend fun commissionToBorderRouterNetwork(
        borderRouterId: DeviceId,
        setupCode: String,
    ): Device = withContext(dependencies.ioDispatcher) {
        val dataset = dependencies.threadBorderRouterClient.readActiveDataset(borderRouterId)
        val deviceId = nextDeviceId()

        dependencies.directCommissioner.commissionThreadDevice(deviceId, setupCode.trim(), dataset)

        commissionDevice(deviceId)
    }

    /**
     * Commissions an nRF7120 Hub (Thread Border Router + Matter-over-Wi-Fi device) over Bluetooth
     * LE onto the Wi-Fi network [ssid] / [password]. Afterwards the hub is marked as a controller
     * of this fabric and granted [privilege] on every device, and, if [threadDataset] is given,
     * it is told to join that Thread network (see [setHubThreadNetwork]).
     *
     * @param setupCode The QR code payload (`MT:...`) or the manual pairing code of the hub.
     */
    suspend fun commissionHub(
        setupCode: String,
        ssid: String,
        password: String,
        threadDataset: ByteArray?,
        privilege: AccessPrivilege = DEFAULT_CONTROLLER_PRIVILEGE,
    ): HubCommissioningResult = withContext(dependencies.ioDispatcher) {
        val deviceId = nextDeviceId()

        directCommissioner.commissionWiFiDevice(deviceId, setupCode.trim(), ssid, password)

        val device = deviceInfoProvider.readDevice(deviceId).copy(isController = true)
        devicesRepository.addDevice(device)
        devicesStateRepository.addDeviceState(deviceId, isOnline = true, isOn = false)

        val threadError = threadDataset?.let { dataset ->
            try {
                setHubThreadNetwork(deviceId, dataset)
                null
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                NordicLogger.error("Setting the hub's Thread network failed: ${e.message}", e)
                e.message ?: e.toString()
            }
        }

        HubCommissioningResult(device, threadError, syncControllerAccess(deviceId, privilege))
    }

    /**
     * Gives the Border Router / hub [borderRouterId] the Thread network [dataset] (active
     * operational dataset TLVs, for example the phone's preferred Thread network) through its
     * Thread Border Router Management cluster. The hub must not have a Thread network yet.
     */
    suspend fun setHubThreadNetwork(borderRouterId: DeviceId, dataset: ByteArray) =
        withContext(dependencies.ioDispatcher) {
            dependencies.threadBorderRouterClient.setActiveDataset(borderRouterId, dataset)
        }

    /** Border Agent ID of the Border Router / hub [borderRouterId] (Thread Border Router Management). */
    suspend fun readBorderAgentId(borderRouterId: DeviceId): ByteArray =
        withContext(dependencies.ioDispatcher) {
            dependencies.threadBorderRouterClient.readBorderAgentId(borderRouterId)
        }

    private suspend fun grantControllerAccess(
        controllerId: DeviceId,
        targetId: DeviceId,
        privilege: AccessPrivilege = DEFAULT_CONTROLLER_PRIVILEGE,
    ): AccessGrantResult = try {
        val changed = accessController.grantAccess(targetId, controllerId, privilege)
        NordicLogger.info(
            "Controller ${controllerId.stringValue} access on device ${targetId.stringValue}: " +
                    if (changed) "granted ($privilege)" else "already granted"
        )
        AccessGrantResult(targetId, error = null)
    } catch (c: CancellationException) {
        throw c
    } catch (e: Exception) {
        NordicLogger.error(
            "Granting controller ${controllerId.stringValue} access on device ${targetId.stringValue} failed: ${e.message}",
            e
        )
        AccessGrantResult(targetId, error = e.message ?: e.toString())
    }

    suspend fun decommissionDevice(deviceId: DeviceId) = withContext(dependencies.ioDispatcher) {
        revokeIfController(deviceId)
        try {
            matterDecommissioner.decommission(deviceId)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            NordicLogger.error("Decommissioning failed: ${e.message}", e)
            throw e
        }

        forget(deviceId)
    }

    suspend fun forceRemoveDevice(deviceId: DeviceId) = withContext(dependencies.ioDispatcher) {
        revokeIfController(deviceId)
        forget(deviceId)
    }

    /** Removes a controller's ACL entries from the other devices (best effort). */
    private suspend fun revokeIfController(deviceId: DeviceId) {
        val devices = getDevices()
        if (devices.none { it.deviceId == deviceId && it.isController }) return

        for (device in devices.filter { it.deviceId != deviceId && !it.isController }) {
            try {
                accessController.revokeAccess(device.deviceId, deviceId)
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                NordicLogger.error(
                    "Revoking controller ${deviceId.stringValue} access on device ${device.deviceId.stringValue} failed: ${e.message}",
                    e
                )
            }
        }
    }

    private suspend fun forget(deviceId: DeviceId) {
        devicesStateRepository.removeDevice(deviceId)
        devicesRepository.removeDevice(deviceId)
        bindingRepository.delete(deviceId)
    }

    val bindings: Flow<List<DeviceBinding>>
        get() = bindingRepository.getAllBinding()

    suspend fun getBindingSourceDevices(): List<Device> {
        return getDevices().filter { it.isBindingCapable() != null }
    }

    fun getEligibleTargetDevices(sourceDeviceId: DeviceId): Flow<List<Device>> {
        return combine(
            devices,
            bindingRepository.getTargetsForDevice(sourceDeviceId),
        ) { devices, bindings ->
            val boundTargets = bindings.map { it.targetNodeId }.toSet()

            devices.filter { it.isBindingSource() != null && it.deviceId !in boundTargets }
        }
    }

    suspend fun bindDevices(
        sourceDeviceId: DeviceId,
        targetDeviceId: DeviceId,
    ): DeviceBinding = withContext(dependencies.ioDispatcher) {
        val devices = getDevices()
        val source = devices.firstOrNull { it.deviceId == sourceDeviceId }
            ?: error("Device $sourceDeviceId is not commissioned into this fabric.")
        val target = devices.firstOrNull { it.deviceId == targetDeviceId }
            ?: error("Device $targetDeviceId is not commissioned into this fabric.")

        val sourceEndpoint = source.isBindingCapable()
            ?: error("Device $sourceDeviceId has no endpoint holding OnOff as a client.")
        val targetEndpoint = target.isBindingSource()
            ?: error("Device $targetDeviceId has no endpoint serving OnOff.")

        val knownNodeIds = devices.map { it.deviceId.longValue }.toSet()
        try {
            bindingController.bind(
                sourceNodeId = sourceDeviceId,
                sourceEndpoint = sourceEndpoint,
                targetNodeId = targetDeviceId,
                targetEndpoint = targetEndpoint,
                clusterId = OnOffClusterInfo.ID,
                knownNodeIds = knownNodeIds,
            )
            // A dimmer switch sends Level Control commands (MoveToLevel on a long press) only
            // through a binding for that cluster, so also bind Level Control when both ends
            // have it.
            val sourceHasLevel = source.endpoints.any {
                it.id == sourceEndpoint && LevelControlClusterInfo.ID in it.clientClusters
            }
            val targetHasLevel = target.endpoints.any {
                it.id == targetEndpoint && LevelControlClusterInfo.ID in it.serverClusters
            }
            if (sourceHasLevel && targetHasLevel) {
                bindingController.bind(
                    sourceNodeId = sourceDeviceId,
                    sourceEndpoint = sourceEndpoint,
                    targetNodeId = targetDeviceId,
                    targetEndpoint = targetEndpoint,
                    clusterId = LevelControlClusterInfo.ID,
                    knownNodeIds = knownNodeIds,
                )
            }
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            NordicLogger.error("Binding failed: ${e.message}", e)
            throw e
        }

        val binding = DeviceBinding(
            id = "${sourceDeviceId.longValue}_${targetDeviceId.longValue}",
            sourceNodeId = sourceDeviceId,
            sourceEndpoint = sourceEndpoint,
            targetNodeId = targetDeviceId,
            targetEndpoint = targetEndpoint,
            clusterId = OnOffClusterInfo.ID,
        )
        bindingRepository.save(binding)

        binding
    }

    val bindingLogs: Flow<String>
        get() = bindingLogsProvider.bindingLogs

    suspend fun nextDeviceId(): DeviceId =
        devicesRepository.incrementAndReturnLastDeviceId()

    override fun toString(): String = "Fabric(id=$id)"

    companion object {
        /**
         * Lets a controller (the hub's rules engine) send commands and write operational and
         * configuration attributes, such as bindings, but not change ACLs.
         */
        val DEFAULT_CONTROLLER_PRIVILEGE = AccessPrivilege.MANAGE
    }
}

/** Result of [Fabric.commissionHub]; [threadError] is `null` if the Thread network was set (or not requested). */
data class HubCommissioningResult(
    val hub: Device,
    val threadError: String?,
    val accessResults: List<AccessGrantResult>,
)

/** Result of granting a controller access on one device; [error] is `null` on success. */
data class AccessGrantResult(
    val deviceId: DeviceId,
    val error: String?,
)
