package no.nordicsemi.nrf.matter.controller

import androidx.compose.runtime.Composable

@Composable
actual fun rememberPreferredThreadNetworkQuery(
    onResult: (Result<PreferredThreadNetwork?>) -> Unit,
): () -> Unit = {
    onResult(Result.failure(UnsupportedOperationException("Not implemented on iOS")))
}

actual fun newThreadNetworkDataset(networkName: String): ByteArray =
    throw UnsupportedOperationException("Creating a Thread network is not implemented on iOS")

@Composable
actual fun rememberThreadCredentialsStore(): suspend (borderAgentId: ByteArray, dataset: ByteArray) -> Unit =
    { _, _ -> throw UnsupportedOperationException("Storing Thread credentials is not implemented on iOS") }
