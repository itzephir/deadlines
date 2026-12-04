package xyz.om3lette.deadlines_api.controllers

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.Positive
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import xyz.om3lette.deadlines_api.data.roles.request.ChangeOrganizationOwnerRequest
import xyz.om3lette.deadlines_api.data.roles.request.ChangeRoleRequest
import xyz.om3lette.deadlines_api.data.roles.response.RolesMetadataResponse
import xyz.om3lette.deadlines_api.data.scopes.userScope.enums.ScopeType
import xyz.om3lette.deadlines_api.data.user.model.User
import xyz.om3lette.deadlines_api.services.RolesService

@RestController
@RequestMapping("/roles")
@Tag(name = "Roles", description = "Role management in organization / thread / event")
class RolesController(
    private val rolesService: RolesService
) {
    @SecurityRequirement(name = "bearerAuth")
    @PostMapping("/organization/{organizationId}")
    @Operation(summary = "Assign an organization role to user")
    fun changeOrganizationRole(
        @AuthenticationPrincipal issuer: User,
        @PathVariable @Positive organizationId: Long,
        @Valid @RequestBody request: ChangeRoleRequest
    ) = rolesService.changeRole(
        issuer, organizationId, request.subjectUsername, request.newRole, ScopeType.ORGANIZATION
    )

    @SecurityRequirement(name = "bearerAuth")
    @PostMapping("/organization/{organizationId}/change-owner")
    @Operation(
        summary = "Change organization owner",
        description = "Owner is demoted to ADMIN while the provided org member is promoted to owner"
    )
    fun changeOrganizationOwner(
        @AuthenticationPrincipal issuer: User,
        @PathVariable @Positive organizationId: Long,
        @Valid @RequestBody request: ChangeOrganizationOwnerRequest
    ) = rolesService.changeOrganizationOwner(
        issuer, organizationId, request.newOwnerUsername
    )

    @SecurityRequirement(name = "bearerAuth")
    @PostMapping("/thread/{threadId}")
    @Operation(summary = "Assign a thread role to user")
    fun changeThreadRole(
        @AuthenticationPrincipal issuer: User,
        @PathVariable @Positive threadId: Long,
        @Valid @RequestBody request: ChangeRoleRequest
    ) = rolesService.changeRole(
        issuer, threadId, request.subjectUsername, request.newRole, ScopeType.THREAD
    )

    @SecurityRequirement(name = "bearerAuth")
    @PostMapping("/event/{eventId}")
    @Operation(summary = "Assign a event role to user")
    fun changeEventRole(
        @AuthenticationPrincipal issuer: User,
        @PathVariable @Positive eventId: Long,
        @Valid @RequestBody request: ChangeRoleRequest
    ) = rolesService.changeRole(
        issuer, eventId, request.subjectUsername, request.newRole, ScopeType.EVENT
    )

    @GetMapping("/metadata")
    @Operation(summary = "Get all roles and assignment permissions")
    fun getMetadata(): RolesMetadataResponse = rolesService.metadata
}
