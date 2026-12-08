package no.nordicsemi.nrf.matter.controller

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.threadnetwork.ThreadNetwork
import com.google.android.gms.threadnetwork.ThreadBorderAgent
import com.google.android.gms.threadnetwork.ThreadNetworkCredentials
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Composable
actual fun rememberPreferredThreadNetworkQuery(
    onResult: (Result<PreferredThreadNetwork?>) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val callback by rememberUpdatedState(onResult)

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode != Activity.RESULT_OK || data == null) {
            callback(Result.failure(ThreadNetworkAccessDeclinedException()))
            return@rememberLauncherForActivityResult
        }
        callback(runCatching {
            val credentials = ThreadNetworkCredentials.fromIntentSenderResultData(data)
            PreferredThreadNetwork(
                networkName = credentials.networkName,
                extendedPanId = credentials.extendedPanId.joinToString("") {
                    (it.toInt() and 0xff).toString(16).padStart(2, '0')
                },
                activeDataset = credentials.activeOperationalDataset,
            )
        })
    }

    return remember(context) {
        {
            ThreadNetwork.getClient(context).preferredCredentials
                .addOnSuccessListener { intentSenderResult ->
                    val sender = intentSenderResult.intentSender
                    if (sender == null) {
                        callback(Result.success(null))
                    } else {
                        launcher.launch(IntentSenderRequest.Builder(sender).build())
                    }
                }
                .addOnFailureListener { callback(Result.failure(it)) }
        }
    }
}

actual fun newThreadNetworkDataset(networkName: String): ByteArray =
    ThreadNetworkCredentials.newRandomizedBuilder()
        .setNetworkName(networkName)
        .build()
        .activeOperationalDataset

@Composable
actual fun rememberThreadCredentialsStore(): suspend (borderAgentId: ByteArray, dataset: ByteArray) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { borderAgentId, dataset ->
            suspendCancellableCoroutine { continuation ->
                ThreadNetwork.getClient(context)
                    .addCredentials(
                        ThreadBorderAgent.newBuilder(borderAgentId).build(),
                        ThreadNetworkCredentials.fromActiveOperationalDataset(dataset),
                    )
                    .addOnSuccessListener { if (continuation.isActive) continuation.resume(Unit) }
                    .addOnFailureListener { if (continuation.isActive) continuation.resumeWithException(it) }
            }
        }
    }
}
