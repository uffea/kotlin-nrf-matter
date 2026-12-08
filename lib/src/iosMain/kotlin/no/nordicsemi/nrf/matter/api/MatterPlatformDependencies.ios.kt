package no.nordicsemi.nrf.matter.api

import no.nordicsemi.nrf.matter.commission.DirectCommissioner
import no.nordicsemi.nrf.matter.controller.AccessController
import no.nordicsemi.nrf.matter.controller.AccessPrivilege
import no.nordicsemi.nrf.matter.controller.ThreadBorderRouterClient
import no.nordicsemi.nrf.matter.model.DeviceId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import no.nordicsemi.nrf.matter.MatterCommissioner
import no.nordicsemi.nrf.matter.adapters.BindingControllerImpl
import no.nordicsemi.nrf.matter.adapters.IOSLoggerImpl
import no.nordicsemi.nrf.matter.adapters.MatterCommissionerImpl
import no.nordicsemi.nrf.matter.adapters.MatterDecommissionerImpl
import no.nordicsemi.nrf.matter.binding.BaseBindingDataSource
import no.nordicsemi.nrf.matter.binding.BindingDataSource
import no.nordicsemi.nrf.matter.binding.BindingLogsProviderImpl
import no.nordicsemi.nrf.matter.binding.DataStoreProvider
import no.nordicsemi.nrf.matter.cluster.IosMatterClient
import no.nordicsemi.nrf.matter.cluster.MatterClient
import no.nordicsemi.nrf.matter.commission.CommissioningTaskProvider
import no.nordicsemi.nrf.matter.commission.IosCommissioningTaskProvider
import no.nordicsemi.nrf.matter.commission.MatterErrorCodeMapper
import no.nordicsemi.nrf.matter.commission.toMatterErrorCode
import no.nordicsemi.nrf.matter.controller.BindingController
import no.nordicsemi.nrf.matter.controller.BindingLogsProvider
import no.nordicsemi.nrf.matter.controller.MatterDecommissioner
import no.nordicsemi.nrf.matter.datasource.DeviceStateDataSource
import no.nordicsemi.nrf.matter.datasource.DevicesDataSource
import no.nordicsemi.nrf.matter.logger.IosLoggerBackend
import no.nordicsemi.nrf.matter.repository.IosDevicesDataSource
import no.nordicsemi.nrf.matter.repository.IosDevicesStateDataSource

fun NordicMatters.initializePlatform() {
    IosLoggerBackend.logger = IOSLoggerImpl()
    initialize(IosPlatformDependencies(), IosLoggerBackend)
}

internal class IosPlatformDependencies : MatterPlatformDependencies {

    val matterCommissioner: MatterCommissioner by lazy { MatterCommissionerImpl() }

    override val devicesDataSource: DevicesDataSource by lazy { IosDevicesDataSource() }
    override val deviceStateDataSource: DeviceStateDataSource by lazy { IosDevicesStateDataSource() }
    override val matterClient: MatterClient by lazy { IosMatterClient() }
    override val matterDecommissioner: MatterDecommissioner by lazy { MatterDecommissionerImpl() }
    override val bindingController: BindingController by lazy { BindingControllerImpl() }
    override val bindingLogsProvider: BindingLogsProvider by lazy { BindingLogsProviderImpl() }

    override val bindingDataSource: BindingDataSource by lazy {
        BaseBindingDataSource(DataStoreProvider().createStorage())
    }

    override val ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    override val errorCodeMapper = MatterErrorCodeMapper { it.toMatterErrorCode() }

    override val commissioningTaskProvider: CommissioningTaskProvider by lazy {
        IosCommissioningTaskProvider(matterCommissioner)
    }

    override val accessController: AccessController = object : AccessController {
        override suspend fun grantAccess(
            targetNodeId: DeviceId,
            subjectNodeId: DeviceId,
            privilege: AccessPrivilege,
        ): Boolean = throw UnsupportedOperationException("Controller access is not implemented on iOS")

        override suspend fun revokeAccess(targetNodeId: DeviceId, subjectNodeId: DeviceId) =
            throw UnsupportedOperationException("Controller access is not implemented on iOS")
    }

    override val threadBorderRouterClient: ThreadBorderRouterClient = object : ThreadBorderRouterClient {
        override suspend fun readActiveDataset(borderRouterId: DeviceId): ByteArray =
            throw UnsupportedOperationException("Reading the Thread dataset is not implemented on iOS")

        override suspend fun readBorderAgentId(borderRouterId: DeviceId): ByteArray =
            throw UnsupportedOperationException("Reading the Border Agent ID is not implemented on iOS")

        override suspend fun setActiveDataset(borderRouterId: DeviceId, dataset: ByteArray) =
            throw UnsupportedOperationException("Setting the Thread dataset is not implemented on iOS")
    }

    override val directCommissioner: DirectCommissioner = object : DirectCommissioner {
        override suspend fun commissionOnNetwork(deviceId: DeviceId, setupCode: String) =
            throw UnsupportedOperationException("On-network commissioning is not implemented on iOS")

        override suspend fun commissionThreadDevice(
            deviceId: DeviceId,
            setupCode: String,
            threadDataset: ByteArray,
        ) = throw UnsupportedOperationException("Direct BLE commissioning is not implemented on iOS")

        override suspend fun commissionWiFiDevice(
            deviceId: DeviceId,
            setupCode: String,
            ssid: String,
            password: String,
        ) = throw UnsupportedOperationException("Direct BLE commissioning is not implemented on iOS")
    }
}

