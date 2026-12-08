package no.nordicsemi.nrf.matter.controller

import no.nordicsemi.nrf.matter.model.DeviceId

/**
 * Access Control List privileges (Matter Core Specification, AccessControlEntryPrivilegeEnum).
 */
enum class AccessPrivilege(val value: Int) {
    VIEW(1),
    OPERATE(3),
    MANAGE(4),
    ADMINISTER(5),
}

/**
 * Grants and revokes access for another node of the same fabric in a device's
 * Access Control List (cluster 0x001F on endpoint 0).
 *
 * Used to let a fabric member that acts as a controller, such as a Border Router
 * with a Matter controller, operate devices commissioned by this app.
 */
interface AccessController {

    /**
     * Ensures that [subjectNodeId] has at least [privilege] on all clusters and endpoints of
     * [targetNodeId] for CASE sessions on this fabric. Idempotent.
     *
     * @return `true` if the ACL was changed, `false` if the access was already granted.
     */
    suspend fun grantAccess(
        targetNodeId: DeviceId,
        subjectNodeId: DeviceId,
        privilege: AccessPrivilege,
    ): Boolean

    /**
     * Removes [subjectNodeId] from every ACL entry of [targetNodeId] on this fabric, dropping
     * entries that are left without subjects. Entries of other subjects are kept.
     */
    suspend fun revokeAccess(targetNodeId: DeviceId, subjectNodeId: DeviceId)
}
