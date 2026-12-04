package xyz.om3lette.deadlines_api.services

import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import xyz.om3lette.deadlines_api.data.common.constraints.DatabaseConstraint
import xyz.om3lette.deadlines_api.configs.properties.EventsProperties
import xyz.om3lette.deadlines_api.data.common.response.PaginationResponse
import xyz.om3lette.deadlines_api.data.permissions.dto.EventScope
import xyz.om3lette.deadlines_api.data.permissions.dto.ThreadScope
import xyz.om3lette.deadlines_api.data.scopes.common.dto.UsernameRolePairList
import xyz.om3lette.deadlines_api.data.scopes.event.dto.EventStatsDTO
import xyz.om3lette.deadlines_api.data.scopes.event.model.Event
import xyz.om3lette.deadlines_api.data.scopes.event.model.EventKind
import xyz.om3lette.deadlines_api.data.scopes.event.repo.EventRepository
import xyz.om3lette.deadlines_api.data.scopes.event.response.EventCreatedResponse
import xyz.om3lette.deadlines_api.data.scopes.event.response.EventResponseParams
import xyz.om3lette.deadlines_api.data.scopes.event.response.EventResponseWithRole
import xyz.om3lette.deadlines_api.data.scopes.thread.repo.ThreadRepository
import xyz.om3lette.deadlines_api.data.scopes.userScope.enums.ScopeRole
import xyz.om3lette.deadlines_api.data.scopes.userScope.enums.ScopeType
import xyz.om3lette.deadlines_api.data.scopes.userScope.model.UserScope
import xyz.om3lette.deadlines_api.data.scopes.userScope.repo.UserScopeRepository
import xyz.om3lette.deadlines_api.data.scopes.userScope.response.UserScopeResponse
import xyz.om3lette.deadlines_api.data.user.model.User
import xyz.om3lette.deadlines_api.exceptions.enums.ErrorCode
import xyz.om3lette.deadlines_api.exceptions.type.StatusCodeException
import xyz.om3lette.deadlines_api.services.notifications.EventReminderPlannerService
import xyz.om3lette.deadlines_api.services.notifications.NotificationService
import xyz.om3lette.deadlines_api.services.permission.PermissionContext
import xyz.om3lette.deadlines_api.services.permission.PermissionService
import xyz.om3lette.deadlines_api.util.jpaRepository.findByIdOr404
import xyz.om3lette.deadlines_api.util.jpaRepository.violatesConstraint
import xyz.om3lette.deadlines_api.util.page.toPaginationResponse
import xyz.om3lette.deadlines_api.util.requirePermission
import java.time.Instant
import java.time.temporal.ChronoUnit

@Service
class EventService(
    private val eventsProperties: EventsProperties,
    private val userScopeRepository: UserScopeRepository,
    private val threadRepository: ThreadRepository,
    private val eventRepository: EventRepository,
    private val eventReminderPlannerService: EventReminderPlannerService,
    private val permissionService: PermissionService,
    private val notificationService: NotificationService
) {
    @Transactional
    fun createEvent(
        issuer: User,
        threadId: Long,
        title: String,
        description: String?,
        due: Instant,
        assignees: UsernameRolePairList,
        kind: EventKind = EventKind.DEADLINE
    ): EventCreatedResponse {
        val now = Instant.now()
        val minExpirationTime = now.plus(eventsProperties.minExpiryMinutes, ChronoUnit.MINUTES)
        if (due.isBefore(minExpirationTime)) {
            throw StatusCodeException(
                statusCode = 400,
                code = ErrorCode.EVENT_INVALID_TIMESTAMP,
                params = EventResponseParams.invalidDueTimestamp(
                    due,
                    eventsProperties.minExpiryMinutes,
                    now
                )
            )
        }
        val thread = threadRepository.findByIdOr404(threadId, ErrorCode.THR_NOT_FOUND)

        requirePermission(
            permissionService.canCreateEvent(issuer, thread)
        )

        val creationTimestamp = Instant.now()
        val event = eventRepository.save(
            Event(
                id = 0,
                thread = thread,
                title = title,
                description = description,
                createdAt = creationTimestamp,
                due = due,
                kind = kind
            )
        )

        val assigneeMap = assignees.filterByScope(ScopeType.EVENT).associateBy { it.username.lowercase() }
        if (assigneeMap.size > eventsProperties.maxAssignees) {
            throw StatusCodeException(409, ErrorCode.EVENT_ASSIGNEE_LIMIT_EXCEEDED)
        }
        val eventAssigneeScopes: MutableList<UserScope> = mutableListOf()
        userScopeRepository.findByScopeTypeScopeIdInAndUsernameInIgnoreCase(
            thread.organization.id,
            ScopeType.ORGANIZATION,
            assigneeMap.keys.map { it }
        )
            .groupBy { it.user.id }.values
            .map { scopes -> scopes.maxBy { it.role.rank } }
            .forEach { userScope ->
                eventAssigneeScopes.add(
                    UserScope(
                        userScope.user,
                        ScopeType.EVENT,
                        event.id,
                        assigneeMap[userScope.user.username.lowercase()]!!.role,
                        creationTimestamp
                    )
                )
            }

        userScopeRepository.saveAll(eventAssigneeScopes)
        eventReminderPlannerService.createNotifications(event, now)

        return EventCreatedResponse(
            eventId = event.id,
            assignees = eventAssigneeScopes.size,
            globalRole = permissionService.getMaxRole(listOf(
                PermissionContext.PermissionKey(ScopeType.EVENT, event.id),
                PermissionContext.PermissionKey(ScopeType.THREAD, thread.id),
                PermissionContext.PermissionKey(ScopeType.ORGANIZATION, thread.organization.id)
            ))
        )
    }

    fun deleteEvent(issuer: User, eventId: Long) {
        val event = eventRepository.findByIdOr404(eventId, ErrorCode.EVENT_NOT_FOUND)

        requirePermission(
            permissionService.canDelete(issuer, EventScope(event))
        )

        eventRepository.delete(event)
    }

    fun addAssignee(issuer: User, eventId: Long, username: String, role: ScopeRole) {
        if (!role.canBeAssignedInScope(ScopeType.EVENT)) {
            throw StatusCodeException(400, ErrorCode.INVITATION_INVALID_ROLE)
        }
        if (username.equals(issuer.username, ignoreCase = true)) {
            throw StatusCodeException(400, ErrorCode.INVITATION_SELF_INVITE)
        }

        val event = eventRepository.findByIdOr404(eventId, ErrorCode.EVENT_NOT_FOUND)
        val newAssignee = userScopeRepository.findByScopeTypeAndScopeIdAndUsernameIgnoreCase(
            username, ScopeType.ORGANIZATION, event.thread.organization.id
        ).orElseThrow{ StatusCodeException(400, ErrorCode.INVITATION_NOT_ORG_MEMBER) }
        requirePermission(
            permissionService.canAddAssignees(issuer, EventScope(event))
        )
        if (userScopeRepository.countEventAssignees(event.id) >= eventsProperties.maxAssignees) {
            throw StatusCodeException(409, ErrorCode.EVENT_ASSIGNEE_LIMIT_EXCEEDED)
        }

        try {
            userScopeRepository.saveAndFlush(
                UserScope(
                    newAssignee.user,
                    ScopeType.EVENT,
                    event.id,
                    role,
                    Instant.now()
                )
            )
        } catch (error: DataIntegrityViolationException) {
            if (!error.violatesConstraint(DatabaseConstraint.PK_USER_SCOPES)) throw error
            throw StatusCodeException(409, ErrorCode.MEMBER_ALREADY_ASSIGNED)
        }
    }

    @Transactional
    fun removeAssignee(issuer: User, eventId: Long, assigneeUsername: String) {
        if (assigneeUsername.equals(issuer.username, ignoreCase = true)) {
            throw StatusCodeException(400, ErrorCode.ACTION_SELF_REMOVAL)
        }

        val permissionDTO = userScopeRepository.findRoleAndUserIdByUsernameLowerAndScopeIdAndScopeType(
            assigneeUsername.lowercase(), eventId, ScopeType.EVENT
        ) ?: throw StatusCodeException(404, ErrorCode.MEMBER_NOT_FOUND)
        val permissionScope = EventScope(
            eventRepository.findByIdOr404(eventId, ErrorCode.EVENT_NOT_FOUND)
        )
        requirePermission(
            permissionService.canRemoveAssignee(issuer, permissionScope, permissionDTO.role)
        )

        userScopeRepository.deleteByUserIdAndScopeId(permissionDTO.userId, null, null, eventId)
    }

    fun getEvent(issuer: User?, eventId: Long): EventResponseWithRole {
        val event = eventRepository.findByIdOr404(eventId, ErrorCode.EVENT_NOT_FOUND)

        requirePermission(
            permissionService.hasAccess(issuer, EventScope(event))
        )

        val stats = prepareEventResponseData(listOf(event))
        return mapEventToFullResponse(issuer, event, stats)
    }

    private fun prepareEventResponseData(events: List<Event>, user: User? = null): Map<Long, EventStatsDTO> {
        val eventIds = mutableSetOf<Long>()
        val threadIds = mutableSetOf<Long>()
        val organizationIds = mutableSetOf<Long>()

        for (event in events) {
            eventIds.add(event.id)
            threadIds.add(event.thread.id)
            organizationIds.add(event.thread.organization.id)
        }

        val eventIdsList = eventIds.toList()
        if (user != null) {
            permissionService.prefetchUserRoles(
                user,
                orgIds = organizationIds.toList(),
                thrIds = threadIds.toList(),
                evtIds = eventIdsList
            )
        }

        return eventRepository.getEventStats(eventIdsList)
            .associateBy { it.eventId }
    }

    private fun mapEventToFullResponse(user: User?, event: Event, stats: Map<Long, EventStatsDTO>) =
        event.toResponse(stats[event.id]!!, permissionService.buildEventPermissions(user, event)).withRole(
            user?.let { permissionService.getRole(event.id, ScopeType.EVENT) },
            user?.let {
                permissionService.getMaxRole(
                    listOf(
                        PermissionContext.PermissionKey(ScopeType.EVENT, event.id),
                        PermissionContext.PermissionKey(ScopeType.THREAD, event.thread.id),
                        PermissionContext.PermissionKey(ScopeType.ORGANIZATION, event.thread.organization.id)
                    )
                ).takeIf {
                    // The goal is to not return a "read only" role
                    maxRole -> maxRole.isHigherThan(ScopeRole.EVT_ASSIGNEE)
                }
            }
        )

    fun getEventsByUser(
        issuer: User,
        pageNumber: Int,
        pageSize: Int
    ): PaginationResponse<EventResponseWithRole> {
        val userEvents = eventRepository.findAllByUser(
            issuer.id, PageRequest.of(pageNumber, pageSize)
        )

        val stats = prepareEventResponseData(userEvents.toList(), issuer)
        return PaginationResponse.fromPage(
            userEvents.map {
                mapEventToFullResponse(issuer, it, stats)
            }
        )
    }

    fun getEventsByThread(
        issuer: User?,
        threadId: Long,
        pageNumber: Int,
        pageSize: Int
    ): PaginationResponse<EventResponseWithRole> {
        val thread = threadRepository.findByIdOr404(threadId, ErrorCode.THR_NOT_FOUND)

        requirePermission(
            permissionService.hasAccess(issuer, ThreadScope(thread))
        )

        val threadEvents = eventRepository.findAllByThread(
            thread, PageRequest.of(pageNumber, pageSize)
        )
        val stats = prepareEventResponseData(threadEvents.toList(), issuer)
        return PaginationResponse.fromPage(
            threadEvents.map {
                mapEventToFullResponse(issuer, it, stats)
            }
        )
    }

    @Transactional
    fun patchEvent(
        issuer: User,
        eventId: Long,
        title: String?,
        description: String?,
        isCompleted: Boolean?,
        due: Instant?
    ) {
        if (
            title == null && description == null &&
            isCompleted == null && due == null
        ) {
            return
        }

        val event = eventRepository.findByIdOr404(eventId, ErrorCode.EVENT_NOT_FOUND)
        requirePermission(
            permissionService.canUpdate(issuer, EventScope(event))
        )
        val wasCompleted = event.isCompleted
        val oldDue = event.due

        if (due != null) {
            val now = Instant.now()
            if (due.isBefore(now)) {
                throw StatusCodeException(
                    400,
                    ErrorCode.EVENT_INVALID_TIMESTAMP,
                    params = EventResponseParams.invalidDueTimestamp(
                        due,
                        eventsProperties.minExpiryMinutes,
                        now
                    )
                )
            }
            event.due = due
        }

        if (title != null) event.title = title
        if (description != null) event.description = description
        if (isCompleted != null) event.isCompleted = isCompleted

        // This by design will not create notifications if due date of a completed event is moved further (!)
        when {
            !wasCompleted && isCompleted == true -> eventReminderPlannerService.deleteNotifications(event)
            wasCompleted && isCompleted == false -> eventReminderPlannerService.reconcileNotifications(event)
            due != null && !event.isCompleted -> eventReminderPlannerService.reconcileNotifications(event)
        }

        eventRepository.save(event)
        if (!event.isCompleted && oldDue != event.due) {
            notificationService.notifyEventDueChanged(event.id, oldDue, event.due)
        }
    }

    fun getEventAssignees(
        issuer: User?,
        eventId: Long,
        pageNumber: Int,
        pageSize: Int
    ): PaginationResponse<UserScopeResponse> {
        val event = eventRepository.findByIdOr404(eventId, ErrorCode.EVENT_NOT_FOUND)

        requirePermission(
            permissionService.hasAccess(issuer, EventScope(event))
        )

        val pageRequest = PageRequest.of(
            pageNumber, pageSize,
            Sort.by("role").descending().and(Sort.by("assignedAt", "user.id"))
        )
        return userScopeRepository.findAllByScopeIdAndScopeType(
            eventId, ScopeType.EVENT, pageRequest
        ).toPaginationResponse { it.toResponse() }
    }
}
