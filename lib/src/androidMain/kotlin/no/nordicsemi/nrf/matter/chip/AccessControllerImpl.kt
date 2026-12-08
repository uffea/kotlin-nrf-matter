package no.nordicsemi.nrf.matter.chip

import chip.devicecontroller.ChipClusters
import chip.devicecontroller.ChipStructs
import kotlinx.coroutines.suspendCancellableCoroutine
import no.nordicsemi.nrf.matter.controller.AccessController
import no.nordicsemi.nrf.matter.controller.AccessPrivilege
import no.nordicsemi.nrf.matter.logger.NordicLogger
import no.nordicsemi.nrf.matter.model.DeviceId
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private typealias AclEntry = ChipStructs.AccessControlClusterAccessControlEntryStruct

/**
 * Edits the Access Control List (cluster 0x001F, endpoint 0) of a device on this app's fabric.
 *
 * The ACL attribute is fabric-scoped: reading it over this fabric's CASE session returns only the
 * entries of this fabric, and writing the list replaces only those entries. The existing entries
 * (at least the Administer entry of this app) are therefore always read first and written back.
 */
internal class AccessControllerImpl(
    private val chipClient: ChipClient,
) : AccessController {

    override suspend fun grantAccess(
        targetNodeId: DeviceId,
        subjectNodeId: DeviceId,
        privilege: AccessPrivilege,
    ): Boolean = withAclCluster(targetNodeId) { cluster ->
        val acl = cluster.awaitReadAcl()
        val subject = subjectNodeId.longValue

        val alreadyGranted = acl.any { entry ->
            entry != null &&
                    entry.authMode == AUTH_MODE_CASE &&
                    entry.privilege >= privilege.value &&
                    entry.subjects?.contains(subject) == true &&
                    entry.targets.isNullOrEmpty()
        }
        if (alreadyGranted) return@withAclCluster false

        acl.add(
            AclEntry(
                privilege.value,
                AUTH_MODE_CASE,
                arrayListOf(subject),
                /* targets: all clusters on all endpoints */ null,
                acl.firstNotNullOfOrNull { it?.fabricIndex },
            )
        )
        cluster.awaitWriteAcl(acl)
        true
    }

    override suspend fun revokeAccess(targetNodeId: DeviceId, subjectNodeId: DeviceId) {
        withAclCluster(targetNodeId) { cluster ->
            val acl = cluster.awaitReadAcl()
            val subject = subjectNodeId.longValue
            if (acl.none { it?.subjects?.contains(subject) == true }) return@withAclCluster

            val updated = acl.filterNotNull().mapNotNull { entry ->
                val subjects = entry.subjects ?: return@mapNotNull entry
                if (!subjects.contains(subject)) return@mapNotNull entry
                val remaining = subjects.filter { it != subject }
                if (remaining.isEmpty()) {
                    null
                } else {
                    AclEntry(
                        entry.privilege,
                        entry.authMode,
                        ArrayList(remaining),
                        entry.targets,
                        entry.fabricIndex,
                    )
                }
            }
            cluster.awaitWriteAcl(ArrayList<AclEntry?>(updated))
        }
    }

    private suspend fun <T> withAclCluster(
        nodeId: DeviceId,
        block: suspend (ChipClusters.AccessControlCluster) -> T,
    ): T {
        val devicePtr = chipClient.getConnectedDevicePointer(nodeId.longValue)
        try {
            return block(ChipClusters.AccessControlCluster(devicePtr, ROOT_ENDPOINT))
        } finally {
            chipClient.chipDeviceController.releaseConnectedDevicePointer(devicePtr)
        }
    }

    private suspend fun ChipClusters.AccessControlCluster.awaitReadAcl(): ArrayList<AclEntry?> =
        suspendCancellableCoroutine { continuation ->
            readAclAttribute(object : ChipClusters.AccessControlCluster.AclAttributeCallback {
                override fun onSuccess(valueList: List<AclEntry?>?) {
                    if (continuation.isActive) continuation.resume(ArrayList(valueList ?: emptyList()))
                }

                override fun onError(ex: Exception) {
                    NordicLogger.error("Reading the ACL failed: $ex", tag = TAG)
                    if (continuation.isActive) continuation.resumeWithException(ex)
                }
            })
        }

    private suspend fun ChipClusters.AccessControlCluster.awaitWriteAcl(acl: ArrayList<AclEntry?>) =
        suspendCancellableCoroutine { continuation ->
            writeAclAttribute(object : ChipClusters.DefaultClusterCallback {
                override fun onSuccess() {
                    if (continuation.isActive) continuation.resume(Unit)
                }

                override fun onError(ex: Exception) {
                    NordicLogger.error("Writing the ACL failed: $ex", tag = TAG)
                    if (continuation.isActive) continuation.resumeWithException(ex)
                }
            }, acl)
        }

    private companion object {
        const val TAG = "AccessController"
        const val ROOT_ENDPOINT = 0
        const val AUTH_MODE_CASE = 2
    }
}
