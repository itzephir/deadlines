package xyz.om3lette.deadlines_api.controllers.event

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Positive
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import xyz.om3lette.deadlines_api.data.common.constraints.PaginationConstraints
import xyz.om3lette.deadlines_api.data.scopes.event.requests.AddEventAssigneeRequest
import xyz.om3lette.deadlines_api.data.scopes.event.requests.PatchEventRequest
import xyz.om3lette.deadlines_api.data.user.model.User
import xyz.om3lette.deadlines_api.services.EventService


@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/events/{eventId}")
@Tag(name = "Events")
class EventController(
    val eventService: EventService
) {
    @DeleteMapping
    @Operation(summary = "Delete event")
    fun deleteEvent(
        @AuthenticationPrincipal user: User,
        @PathVariable @Positive eventId: Long
    ) = eventService.deleteEvent(user, eventId)

    @GetMapping
    @Operation(summary = "Get event data")
    fun getEvent(
        @AuthenticationPrincipal user: User?,
        @PathVariable @Positive eventId: Long
    ) = eventService.getEvent(user, eventId)

    @PatchMapping
    @Operation(summary = "Update event data")
    fun patchEvent(
        @AuthenticationPrincipal user: User,
        @PathVariable @Positive eventId: Long,
        @Valid @RequestBody request: PatchEventRequest
    ) = eventService.patchEvent(
        user,
        eventId,
        request.title,
        request.description,
        request.isCompleted,
        request.due
    )

    @PostMapping("/assignees")
    @Operation(operationId = "addEventAssignee", summary = "Add event assignees")
    fun addAssignees(
        @AuthenticationPrincipal user: User,
        @PathVariable @Positive eventId: Long,
        @Valid @RequestBody request: AddEventAssigneeRequest
    ) = eventService.addAssignee(user, eventId, request.username, request.role)

    @GetMapping("/assignees")
    @Operation(
        operationId = "getEventAssignees",
        summary = "Get event assignees",
        description = "Returns a page of explicit event assignees. " +
                      "Higher role users in the organization or thread are not included."
    )
    fun getAssignees(
        @AuthenticationPrincipal user: User?,
        @PathVariable @Positive eventId: Long,
        @RequestParam("page") @Min(PaginationConstraints.PAGE_MIN) pageNumber: Int,
        @RequestParam("size")
        @Min(PaginationConstraints.PAGE_SIZE_MIN)
        @Max(PaginationConstraints.PAGE_SIZE_MAX)
        pageSize: Int
    ) = eventService.getEventAssignees(user, eventId, pageNumber, pageSize)

    @DeleteMapping("/assignees/{assigneeUsername}")
    @Operation(operationId = "removeEventAssignee", summary = "Remove an assignee")
    fun removeAssignee(
        @AuthenticationPrincipal user: User,
        @PathVariable @Positive eventId: Long,
        @PathVariable assigneeUsername: String
    ) = eventService.removeAssignee(user, eventId, assigneeUsername)

}
