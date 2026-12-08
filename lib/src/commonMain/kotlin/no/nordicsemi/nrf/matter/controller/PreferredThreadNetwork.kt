package no.nordicsemi.nrf.matter.controller

import androidx.compose.runtime.Composable

/** Thread network that the platform's commissioning flow provisions to new Thread devices. */
class PreferredThreadNetwork(
    val networkName: String,
    val extendedPanId: String,
    /** Active operational dataset (TLVs) of the network. */
    val activeDataset: ByteArray,
)

/** The user declined to share the platform's Thread network credentials. */
class ThreadNetworkAccessDeclinedException : Exception("Access to the phone's Thread network was declined")

/**
 * Returns a function that asks the platform for its preferred Thread network credentials and
 * reports the result: `null` when the platform has none, [ThreadNetworkAccessDeclinedException]
 * when the user declined, or another failure.
 *
 * On Android this is the Google Play Services Thread Network API, which shows a consent dialog.
 */
@Composable
expect fun rememberPreferredThreadNetworkQuery(
    onResult: (Result<PreferredThreadNetwork?>) -> Unit,
): () -> Unit

/**
 * Active operational dataset (TLVs) of a new Thread network with random credentials (PAN ID,
 * extended PAN ID, network key, PSKc, mesh-local prefix, channel) and [networkName].
 */
expect fun newThreadNetworkDataset(networkName: String): ByteArray

/**
 * Returns a function that stores Thread network credentials ([dataset]) on the platform for the
 * Border Agent [borderAgentId], so that the platform's commissioning flow can provision the
 * network to new Thread devices.
 */
@Composable
expect fun rememberThreadCredentialsStore(): suspend (borderAgentId: ByteArray, dataset: ByteArray) -> Unit
