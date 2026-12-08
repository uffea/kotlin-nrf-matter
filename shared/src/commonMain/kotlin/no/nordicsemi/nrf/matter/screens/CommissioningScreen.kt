package no.nordicsemi.nrf.matter.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import no.nordicsemi.nrf.matter.api.NordicMatters
import no.nordicsemi.nrf.matter.commission.CommissioningErrorScreen
import no.nordicsemi.nrf.matter.commission.CommissioningException
import no.nordicsemi.nrf.matter.commission.CommissioningInProgressScreen
import no.nordicsemi.nrf.matter.commission.rememberCommissioningTask
import no.nordicsemi.nrf.matter.controller.newThreadNetworkDataset
import no.nordicsemi.nrf.matter.controller.rememberPreferredThreadNetworkQuery
import no.nordicsemi.nrf.matter.controller.rememberThreadCredentialsStore
import no.nordicsemi.nrf.matter.logger.NordicLogger
import no.nordicsemi.nrf.matter.model.Device
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

sealed interface CommissioningScreenState {
    data object InProgress : CommissioningScreenState
    data class Error(val error: CommissioningException) : CommissioningScreenState

    /** A hub was added, but giving it the phone's preferred Thread network did not work. */
    data class HubThreadFailed(val message: String) : CommissioningScreenState
}

@Composable
fun CommissioningScreen(onBack: () -> Unit, navigateToLogs: () -> Unit) {
    val fabric = NordicMatters.defaultFabric
    val scope = rememberCoroutineScope()
    val state =
        remember { mutableStateOf<CommissioningScreenState>(CommissioningScreenState.InProgress) }
    val pendingHub = remember { mutableStateOf<Device?>(null) }

    val storeThreadCredentials = rememberThreadCredentialsStore()

    // A hub added with the + button (Wi-Fi from the platform's flow) gets the phone's preferred
    // Thread network as its Border Router network, through its Thread Border Router Management
    // cluster, once the platform has returned the network (the user may be asked to allow it).
    // When the phone has no Thread network (for example on a Wi-Fi network without a Thread
    // Border Router), the hub forms a new one and the phone stores its credentials, so that
    // Thread devices added later with + join the hub's network.
    val queryPreferredThreadNetwork = rememberPreferredThreadNetworkQuery { result ->
        val hub = pendingHub.value ?: return@rememberPreferredThreadNetworkQuery
        if (result.isFailure) {
            state.value = CommissioningScreenState.HubThreadFailed(
                "The phone did not share its Thread network (" +
                        (result.exceptionOrNull()?.message ?: "unknown error") + ")."
            )
            return@rememberPreferredThreadNetworkQuery
        }
        val network = result.getOrNull()
        if (network == null) {
            scope.launch {
                val name = "nRF7120-" + Random.nextInt(0x10000).toString(16).uppercase().padStart(4, '0')
                try {
                    NordicLogger.info("The phone has no Thread network: hub ${hub.deviceId.stringValue} forms '$name'")
                    val dataset = newThreadNetworkDataset(name)
                    fabric.setHubThreadNetwork(hub.deviceId, dataset)
                    val borderAgentId = fabric.readBorderAgentId(hub.deviceId)
                    storeThreadCredentials(borderAgentId, dataset)
                    NordicLogger.info("Stored the credentials of '$name' on the phone")
                    onBack()
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Exception) {
                    NordicLogger.error("Creating the Thread network failed: ${e.message}", e)
                    state.value = CommissioningScreenState.HubThreadFailed(
                        "Creating the Thread network '$name' failed: ${e.message ?: e}"
                    )
                }
            }
            return@rememberPreferredThreadNetworkQuery
        }
        scope.launch {
            try {
                NordicLogger.info("Giving hub ${hub.deviceId.stringValue} the Thread network '${network.networkName}'")
                fabric.setHubThreadNetwork(hub.deviceId, network.activeDataset)
                onBack()
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                NordicLogger.error("Setting the hub's Thread network failed: ${e.message}", e)
                state.value = CommissioningScreenState.HubThreadFailed(
                    "Joining '${network.networkName}' failed: ${e.message ?: e}"
                )
            }
        }
    }

    val commissioningTask = rememberCommissioningTask(
        fabric = fabric,
        onSuccess = { deviceId ->
            val device = fabric.commissionDevice(deviceId)
            if (device.isThreadBorderRouter && !fabric.hasThreadNetwork(device.deviceId)) {
                pendingHub.value = device
                queryPreferredThreadNetwork()
            } else {
                onBack()
            }
        },
        onError = {
            state.value = CommissioningScreenState.Error(it)
        },
    )

    LaunchedEffect(commissioningTask) {
        commissioningTask.startCommissioning()
    }

    NordicLogger.info("State: ${state.value}")

    when (val state = state.value) {
        CommissioningScreenState.InProgress -> CommissioningInProgressScreen()
        is CommissioningScreenState.Error -> CommissioningErrorScreen(
            state.error,
            onBack,
            navigateToLogs
        )
        is CommissioningScreenState.HubThreadFailed -> Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Hub added", style = MaterialTheme.typography.titleLarge)
            Text(
                state.message + " The hub runs on Wi-Fi without Thread; to retry, factory-reset " +
                        "the hub and add it again with +.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onBack) { Text("OK") }
        }
    }
}
