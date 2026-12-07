package xyz.om3lette.deadlines_api.services.permission

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import xyz.om3lette.deadlines_api.configs.properties.UsersProperties
import xyz.om3lette.deadlines_api.data.attachments.model.Attachment
import xyz.om3lette.deadlines_api.data.attachments.reponse.AttachmentPermissions
import xyz.om3lette.deadlines_api.data.permissions.dto.EventScope
import xyz.om3lette.deadlines_api.data.permissions.dto.OrganizationScope
import xyz.om3lette.deadlines_api.data.permissions.dto.PermissionScope
import xyz.om3lette.deadlines_api.data.permissions.dto.ThreadScope
import xyz.om3lette.deadlines_api.data.scopes.event.dto.EventPermissions
import xyz.om3lette.deadlines_api.data.scopes.event.model.Event
import xyz.om3lette.deadlines_api.data.scopes.organization.dto.OrganizationPermissions
import xyz.om3lette.deadlines_api.data.scopes.organization.enums.OrganizationType
import xyz.om3lette.deadlines_api.data.scopes.organization.model.Organization
import xyz.om3lette.deadlines_api.data.scopes.organization.model.OrganizationInvitation
import xyz.om3lette.deadlines_api.data.scopes.thread.dto.ThreadPermissions
import xyz.om3lette.deadlines_api.data.scopes.thread.model.Thread
import xyz.om3lette.deadlines_api.data.scopes.userScope.enums.ScopeRole
import xyz.om3lette.deadlines_api.data.scopes.userScope.enums.ScopeType
import xyz.om3lette.deadlines_api.data.scopes.userScope.repo.UserScopeRepository
import xyz.om3lette.deadlines_api.data.user.model.User
import xyz.om3lette.deadlines_api.util.user.isAdminOr
import xyz.om3lette.deadlines_api.util.user.isAdminOrHasRoleAnd

@Service
class PermissionService(
    private val userScopeRepository: UserScopeRepository,
    private val permissionContext: PermissionContext,
    private val usersProperties: UsersProperties
) {
    private val logger = LoggerFactory.getLogger(PermissionService::class.java)

    private fun roleForOrganizationLazy(user: User, organizationId: Long): () -> ScopeRole? =
        {
            permissionContext.getOrLoadBatch(OrganizationScope(organizationId)) {
                userScopeRepository.findUserRolesInScope(
                    userId = user.id, orgId = organizationId, null, null
                )
            }
        }

        private fun roleForThreadLazy(user: User, thread: Thread): () -> ScopeRole? =
        {
            permissionContext.getOrLoadBatch(ThreadScope(thread)) {
                userScopeRepository.findUserRolesInScope(
                    userId = user.id, orgId = thread.organization.id, thread.id, null
                )
            }
        }

    private fun roleForEventLazy(user: User, event: Event): () -> ScopeRole? =
        {
            permissionContext.getOrLoadBatch(EventScope(event)) {
                userScopeRepository.findUserRolesInScope(
                    userId = user.id, orgId = event.thread.organization.id, event.thread.id, event.id
                )
            }
        }

    fun findRoleByPermissionScopeLazy(issuer: User, permissionScope: PermissionScope): () -> ScopeRole? =
        when (permissionScope) {
            is OrganizationScope -> roleForOrganizationLazy(issuer, permissionScope.orgId)
            is ThreadScope -> roleForThreadLazy(issuer, permissionScope.thread)
            is EventScope -> roleForEventLazy(issuer, permissionScope.event)
        }

    /*
        Organization permissions:
     */
    private fun hasOrganizationAccess(issuer: User?, organization: Organization): Boolean {
        if (organization.type == OrganizationType.PUBLIC) return true
        if (issuer == null) return false
        return issuer.isAdminOr { roleForOrganizationLazy(issuer, organization.id)() != null }
    }

    private fun canDeleteOrganization(issuer: User, organizationId: Long): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForOrganizationLazy(issuer, organizationId)) { role ->
            role.isEqualOrHigherThan(ScopeRole.ORG_OWNER)
        }

    private fun canUpdateOrganization(issuer: User, organizationId: Long): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForOrganizationLazy(issuer, organizationId)) { role ->
            role.isEqualOrHigherThan(ScopeRole.ORG_OWNER)
        }

    fun canChangeOrganizationVisibility(issuer: User, organizationId: Long): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForOrganizationLazy(issuer, organizationId)) { role ->
            role.isEqualOrHigherThan(ScopeRole.ORG_OWNER)
        }

    private fun canManageOrganizationMembers(issuer: User, organizationId: Long): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForOrganizationLazy(issuer, organizationId)) { role ->
            role.isEqualOrHigherThan(ScopeRole.ORG_ADMIN)
        }

    fun prefetchUserRoles(
        user: User,
        orgIds: List<Long> = emptyList(),
        thrIds: List<Long> = emptyList(),
        evtIds: List<Long> = emptyList()
    ) {
        if (orgIds.isEmpty() && thrIds.isEmpty() && evtIds.isEmpty()) return
        permissionContext.putAll(
            userScopeRepository.findUserRolesInScopes(
                user.id, orgIds, thrIds, evtIds
            )
        )
    }


    /**
     * Computes all relevant organization permissions/
     *
     * IMPORTANT: if calling for a list of unique organization it is advices to call `prefetchUserRoles` first
     */
    fun buildOrganizationPermissions(issuer: User?, organizationId: Long) =
        if (issuer == null) {
            OrganizationPermissions(
                update = false,
                delete = false,
                manageRoles = false,
                invite = false,
                createThreads = false
            )
        } else {
            OrganizationPermissions(
                update = canUpdateOrganization(issuer, organizationId),
                delete = canDeleteOrganization(issuer, organizationId),
                manageRoles = canManageOrganizationMembers(issuer, organizationId),
                invite = canSendOrganizationInvitation(issuer, organizationId),
                createThreads = canCreateThread(issuer, organizationId)
            )
        }

    fun buildThreadPermissions(issuer: User?, thread: Thread) =
        if (issuer == null) {
            ThreadPermissions(update = false, delete = false, manageAssignees = false, createEvents = false)
        } else {
            ThreadPermissions(
                update = canUpdateThread(issuer, thread),
                delete = canDeleteThread(issuer, thread),
                manageAssignees = canManageThreadAssignees(issuer, thread),
                createEvents = canCreateEvent(issuer, thread)
            )
        }

    fun buildEventPermissions(issuer: User?, event: Event) =
        if (issuer == null) {
            EventPermissions(update = false, delete = false, manageAssignees = false, manageAttachments = false)
        } else {
            EventPermissions(
                update = canUpdateEvent(issuer, event),
                delete = canDeleteEvent(issuer, event),
                manageAssignees = canManageEventAssignees(issuer, event),
                manageAttachments = canManageEventAttachments(issuer, event)
            )
        }

    fun buildEventAttachmentPermissions(issuer: User?, evtAttachment: Attachment) =
        if (issuer == null) {
            AttachmentPermissions(update = false, delete = false)
        } else {
            AttachmentPermissions(
                update = canUpdateEventAttachment(issuer, evtAttachment),
                delete = canDeleteEventAttachment(issuer, evtAttachment),
            )
        }

    /*
        Thread permissions:
     */
    private fun hasThreadAccess(issuer: User?, thread: Thread): Boolean {
        if (thread.organization.type == OrganizationType.PUBLIC) return true
        if (issuer == null) return false
        return issuer.isAdminOrHasRoleAnd(roleForThreadLazy(issuer, thread)) { role ->
            role.isEqualOrHigherThan(ScopeRole.THR_ASSIGNEE)
        }
    }

    fun canCreateThread(issuer: User, organizationId: Long): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForOrganizationLazy(issuer, organizationId)) { role ->
            role.isEqualOrHigherThan(ScopeRole.ORG_ADMIN)
        }

    private fun canDeleteThread(issuer: User, thread: Thread): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForThreadLazy(issuer, thread)) { role ->
            role.isEqualOrHigherThan(ScopeRole.THR_OWNER)
        }

    private fun canUpdateThread(issuer: User, thread: Thread): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForThreadLazy(issuer, thread)) { role ->
            role.isEqualOrHigherThan(ScopeRole.THR_ADMIN)
        }

    private fun canManageThreadAssignees(issuer: User, thread: Thread): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForThreadLazy(issuer, thread)) { role ->
            role.isEqualOrHigherThan(ScopeRole.THR_ADMIN)
        }

    /*
        Event permissions:
     */
    private fun hasEventAccess(issuer: User?, event: Event): Boolean {
        if (event.thread.organization.type == OrganizationType.PUBLIC) return true
        if (issuer == null) return false
        return issuer.isAdminOrHasRoleAnd(roleForEventLazy(issuer, event)) { role ->
            role.isEqualOrHigherThan(ScopeRole.EVT_ASSIGNEE)
        }
    }

    fun canCreateEvent(issuer: User, thread: Thread): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForThreadLazy(issuer, thread)) { role ->
            role.isEqualOrHigherThan(ScopeRole.THR_ADMIN)
        }

    private fun canDeleteEvent(issuer: User, event: Event): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForEventLazy(issuer, event)) { role ->
            role.isEqualOrHigherThan(ScopeRole.THR_ADMIN)
        }

    private fun canUpdateEvent(issuer: User, event: Event): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForEventLazy(issuer, event)) { role ->
            role.isEqualOrHigherThan(ScopeRole.THR_ADMIN)
        }

    private fun canManageEventAssignees(issuer: User, event: Event): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForEventLazy(issuer, event)) { role ->
            role.isEqualOrHigherThan(ScopeRole.THR_ADMIN)
        }

    // ===========================
    // Events attachments
    // ===========================
    fun canManageEventAttachments(issuer: User, event: Event): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForEventLazy(issuer, event)) { role ->
            role.isEqualOrHigherThan(ScopeRole.EVT_ASSIGNEE)
        }

    fun canUpdateEventAttachment(issuer: User, attachment: Attachment): Boolean =
        issuer.isAdminOr { issuer.id == attachment.uploadedBy?.id }

    fun canDeleteEventAttachment(issuer: User, attachment: Attachment): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForEventLazy(issuer, attachment.event)) { role ->
            role.isEqualOrHigherThan(ScopeRole.THR_ADMIN) || issuer.id == attachment.uploadedBy?.id
        }

    /*
        Helper wrappers
     */
    fun canAddAssignees(issuer: User, permissionScope: PermissionScope) =
        when (permissionScope) {
            is OrganizationScope -> canManageOrganizationMembers(issuer, permissionScope.orgId)
            is ThreadScope -> canManageThreadAssignees(issuer, permissionScope.thread)
            is EventScope -> canManageEventAssignees(issuer, permissionScope.event)
        }

    fun canRemoveAssignee(issuer: User, permissionScope: PermissionScope, memberRole: ScopeRole): Boolean {
        if (!canAddAssignees(issuer, permissionScope))
            return false
        val userRole: ScopeRole = when (permissionScope) {
            is OrganizationScope -> roleForOrganizationLazy(issuer, permissionScope.orgId)
            is ThreadScope -> roleForThreadLazy(issuer, permissionScope.thread)
            is EventScope -> roleForEventLazy(issuer, permissionScope.event)
        }() ?: return false

        return userRole.isHigherThan(memberRole)
    }

    /**
     * Checks if a user has access to a scope.
     *
     * **WARNING**: `OrganizationScope.organization` must be provided
     */
    fun hasAccess(issuer: User?, permissionScope: PermissionScope) =
        when (permissionScope) {
            is OrganizationScope ->
                if (permissionScope.organization != null) {
                    hasOrganizationAccess(issuer, permissionScope.organization)
                } else {
                    logger.error("Organization field was not provided. Unable to verify organization access")
                    false
                }
            is ThreadScope -> hasThreadAccess(issuer, permissionScope.thread)
            is EventScope -> hasEventAccess(issuer, permissionScope.event)
        }

    fun canDelete(issuer: User, permissionScope: PermissionScope) =
        when (permissionScope) {
            is OrganizationScope -> canDeleteOrganization(issuer, permissionScope.orgId)
            is ThreadScope -> canDeleteThread(issuer, permissionScope.thread)
            is EventScope -> canDeleteEvent(issuer, permissionScope.event)
        }

    fun canUpdate(issuer: User, permissionScope: PermissionScope) =
        when (permissionScope) {
            is OrganizationScope -> canUpdateOrganization(issuer, permissionScope.orgId)
            is ThreadScope -> canUpdateThread(issuer, permissionScope.thread)
            is EventScope -> canUpdateEvent(issuer, permissionScope.event)
        }

    /*
        Invitation permissions:
    */
    fun canSendOrganizationInvitation(issuer: User, organizationId: Long): Boolean =
        issuer.isAdminOrHasRoleAnd(roleForOrganizationLazy(issuer, organizationId)) { role ->
            role.isEqualOrHigherThan(ScopeRole.ORG_ADMIN)
        }

    fun canAccessOrganizationInvitation(issuer: User, invitation: OrganizationInvitation): Boolean =
        issuer.isAdminOr {
            invitation.invitedBy.id == issuer.id || invitation.invitedUser.id == issuer.id
        }

    /*
        Integration permissions
     */
    fun canLinkAccount(issuer: User, accountsLinkedForMessenger: Int) =
        issuer.isAdminOr {
            accountsLinkedForMessenger < usersProperties.maxLinkedAccountsPerMessenger
        }

    fun canManageIntegrationChat(issuer: User, issuerHasMessengerChatAdminRights: Boolean) =
        issuer.isAdminOr { issuerHasMessengerChatAdminRights }

    /*
        Roles permissions
     */

    /**
     * Checks if issuer's role `issuerCurrentRole` is high enough to assign `roleToAssign`.
     */
    private fun canAssignWithCurrentRole(issuerCurrentRole: ScopeRole, roleToAssign: ScopeRole): Boolean {
        return issuerCurrentRole.isHigherThan(roleToAssign)
    }

    fun canChangeRole(issuer: User, permissionScope: PermissionScope, newRole: ScopeRole): Boolean {
            if (!canAddAssignees(issuer, permissionScope)) return false
            return issuer.isAdminOrHasRoleAnd(findRoleByPermissionScopeLazy(issuer, permissionScope)) { role ->
                // '<'  Implicitly forbids multiple organization owners
                canAssignWithCurrentRole(role, newRole)
            }
        }

    /**
     * Calculates whether a user with role `role` can assign each role in `scopeRoles` presuming that he
     * has canManage permission for the scope
     */
    fun canReassignWithTheGivenRole(role: ScopeRole, scopeRoles: List<ScopeRole>): List<Boolean> {
        val canAssign: MutableList<Boolean> = mutableListOf()
        for (attemptedRole in scopeRoles) {
            canAssign.add(canAssignWithCurrentRole(role, attemptedRole))
        }
        return canAssign.toList()
    }

    fun getRole(scopeId: Long, scopeType: ScopeType) = permissionContext.get(scopeId, scopeType)

    fun getMaxRole(keys: List<PermissionContext.PermissionKey>) = keys.mapNotNull {
        permissionContext.get(it.scopeId, it.scopeType)
    }.maxBy { it.rank }
}
