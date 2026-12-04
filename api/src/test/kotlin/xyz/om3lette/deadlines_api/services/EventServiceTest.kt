package xyz.om3lette.deadlines_api.services

import io.mockk.CapturingSlot
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll
import org.junit.jupiter.api.assertThrows
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import xyz.om3lette.deadlines_api.DomainObjectBuilder
import xyz.om3lette.deadlines_api.db.constraintViolation
import xyz.om3lette.deadlines_api.data.common.constraints.DatabaseConstraint
import xyz.om3lette.deadlines_api.configs.properties.EventsProperties
import xyz.om3lette.deadlines_api.data.permissions.dto.EventScope
import xyz.om3lette.deadlines_api.data.permissions.dto.ThreadScope
import xyz.om3lette.deadlines_api.data.scopes.event.dto.EventPermissions
import xyz.om3lette.deadlines_api.data.scopes.event.dto.EventStatsDTO
import xyz.om3lette.deadlines_api.data.scopes.event.model.Event
import xyz.om3lette.deadlines_api.data.scopes.event.model.EventKind
import xyz.om3lette.deadlines_api.data.scopes.common.dto.UsernameRolePairList
import xyz.om3lette.deadlines_api.data.scopes.event.repo.EventRepository
import xyz.om3lette.deadlines_api.data.scopes.organization.model.Organization
import xyz.om3lette.deadlines_api.data.scopes.thread.model.Thread
import xyz.om3lette.deadlines_api.data.scopes.thread.repo.ThreadRepository
import xyz.om3lette.deadlines_api.data.scopes.userScope.enums.ScopeRole
import xyz.om3lette.deadlines_api.data.scopes.userScope.enums.ScopeType
import xyz.om3lette.deadlines_api.data.scopes.userScope.model.UserScope
import xyz.om3lette.deadlines_api.data.scopes.userScope.repo.UserScopeRepository
import xyz.om3lette.deadlines_api.data.user.model.User
import xyz.om3lette.deadlines_api.exceptions.enums.ErrorCode
import xyz.om3lette.deadlines_api.exceptions.type.StatusCodeException
import xyz.om3lette.deadlines_api.services.notifications.EventReminderPlannerService
import xyz.om3lette.deadlines_api.services.notifications.NotificationService
import xyz.om3lette.deadlines_api.services.permission.PermissionService
import java.time.Instant
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EventServiceTest {
    private val maxAssignees = 2L
    private val userScopeRepository: UserScopeRepository = mockk()
    private val threadRepository: ThreadRepository = mockk()
    private val eventRepository: EventRepository = mockk()
    private val eventReminderPlannerService: EventReminderPlannerService = mockk()
    private val permissionService: PermissionService = mockk()
    private val notificationService: NotificationService = mockk()
    private val eventService = EventService(
        EventsProperties(maxAssignees = maxAssignees),
        userScopeRepository,
        threadRepository,
        eventRepository,
        eventReminderPlannerService,
        permissionService,
        notificationService
    )

    private lateinit var issuer: User
    private lateinit var assignee: User
    private lateinit var organization: Organization
    private lateinit var thread: Thread
    private lateinit var event: Event
    private lateinit var organizationMembership: UserScope

    private fun eventScope() = EventScope(event)

    @BeforeEach
    fun commonHappyStubs() {
        issuer = DomainObjectBuilder.userBob()
        assignee = DomainObjectBuilder.userAlice()
        organization = DomainObjectBuilder.organization()
        thread = DomainObjectBuilder.thread(organization)
        event = DomainObjectBuilder.event(thread)
        organizationMembership = DomainObjectBuilder.userScope(
            user = assignee,
            scopeType = ScopeType.ORGANIZATION,
            scopeId = organization.id,
            role = ScopeRole.ORG_MEMBER
        )

        every { eventRepository.findById(event.id) } returns Optional.of(event)
    }

    @Nested
    inner class CreateEntry {
        private val saved = slot<Event>()

        @BeforeEach
        fun stubs() {
            every { threadRepository.findById(thread.id) } returns Optional.of(thread)
            every { permissionService.canCreateEvent(issuer, thread) } returns true
            every { eventRepository.save(capture(saved)) } answers { firstArg<Event>().copy(id = 100) }
            every { userScopeRepository.findByScopeTypeScopeIdInAndUsernameInIgnoreCase(any(), any(), any()) } returns emptyList()
            every { userScopeRepository.saveAll(any<List<UserScope>>()) } answers { firstArg() }
            every { eventReminderPlannerService.createNotifications(any(), any()) } just Runs
            every { permissionService.getMaxRole(any()) } returns ScopeRole.ORG_OWNER
        }

        @Test
        fun `new alerts are persisted and receive reminders`() {
            val due = Instant.now().plusSeconds(86400)
            eventService.createEvent(issuer, thread.id, "Release day", null, due, UsernameRolePairList(emptyList()), EventKind.ALERT)

            assertEquals(EventKind.ALERT, saved.captured.kind)
            assertEquals(false, saved.captured.isCompleted)
            verify(exactly = 1) { eventReminderPlannerService.createNotifications(match { it.kind == EventKind.ALERT && it.due == due }, any()) }
        }

        @Test
        fun `creation defaults to event for existing clients`() {
            eventService.createEvent(issuer, thread.id, "Task", null, Instant.now().plusSeconds(86400), UsernameRolePairList(emptyList()))

            assertEquals(EventKind.DEADLINE, saved.captured.kind)
        }
    }

    @Nested
    inner class AddAssignee {
        private val savedUserScopeSlot: CapturingSlot<UserScope> = slot()

        @BeforeEach
        fun commonHappyStubs() {
            every {
                userScopeRepository.findByScopeTypeAndScopeIdAndUsernameIgnoreCase(
                    assignee.username,
                    ScopeType.ORGANIZATION,
                    organization.id
                )
            } returns Optional.of(organizationMembership)
            every { permissionService.canAddAssignees(issuer, eventScope()) } returns true
            every { userScopeRepository.countEventAssignees(event.id) } returns 0
            every { userScopeRepository.saveAndFlush(capture(savedUserScopeSlot)) } returnsArgument 0
        }

        @Test
        fun `invalid event role throws 400`() {
            val error = assertThrows<StatusCodeException> {
                eventService.addAssignee(issuer, event.id, assignee.username, ScopeRole.THR_ASSIGNEE)
            }

            assertAll(
                { assertEquals(400, error.statusCode) },
                { assertEquals(ErrorCode.INVITATION_INVALID_ROLE, error.code) },
                { verify(exactly = 0) { userScopeRepository.saveAndFlush(any()) } }
            )
        }

        @Test
        fun `assigning issuer throws 400`() {
            val error = assertThrows<StatusCodeException> {
                eventService.addAssignee(issuer, event.id, issuer.username.uppercase(), ScopeRole.EVT_ASSIGNEE)
            }

            assertAll(
                { assertEquals(400, error.statusCode) },
                { assertEquals(ErrorCode.INVITATION_SELF_INVITE, error.code) },
                { verify(exactly = 0) { userScopeRepository.saveAndFlush(any()) } }
            )
        }

        @Test
        fun `missing event throws 404`() {
            every { eventRepository.findById(event.id) } returns Optional.empty()

            val error = assertThrows<StatusCodeException> {
                eventService.addAssignee(issuer, event.id, assignee.username, ScopeRole.EVT_ASSIGNEE)
            }

            assertAll(
                { assertEquals(404, error.statusCode) },
                { assertEquals(ErrorCode.EVENT_NOT_FOUND, error.code) },
                { verify(exactly = 0) { userScopeRepository.saveAndFlush(any()) } }
            )
        }

        @Test
        fun `assignee outside organization throws 400`() {
            every {
                userScopeRepository.findByScopeTypeAndScopeIdAndUsernameIgnoreCase(
                    assignee.username,
                    ScopeType.ORGANIZATION,
                    organization.id
                )
            } returns Optional.empty()

            val error = assertThrows<StatusCodeException> {
                eventService.addAssignee(issuer, event.id, assignee.username, ScopeRole.EVT_ASSIGNEE)
            }

            assertAll(
                { assertEquals(400, error.statusCode) },
                { assertEquals(ErrorCode.INVITATION_NOT_ORG_MEMBER, error.code) },
                { verify(exactly = 0) { userScopeRepository.saveAndFlush(any()) } }
            )
        }

        @Test
        fun `insufficient permissions throws 403`() {
            every { permissionService.canAddAssignees(issuer, eventScope()) } returns false

            val error = assertThrows<StatusCodeException> {
                eventService.addAssignee(issuer, event.id, assignee.username, ScopeRole.EVT_ASSIGNEE)
            }

            assertAll(
                { assertEquals(403, error.statusCode) },
                { assertEquals(ErrorCode.AUTH_INSUFFICIENT_PERMISSIONS, error.code) },
                { verify(exactly = 0) { userScopeRepository.saveAndFlush(any()) } }
            )
        }

        @Test
        fun `assignee limit reached throws 409`() {
            every { userScopeRepository.countEventAssignees(event.id) } returns maxAssignees

            val error = assertThrows<StatusCodeException> {
                eventService.addAssignee(issuer, event.id, assignee.username, ScopeRole.EVT_ASSIGNEE)
            }

            assertAll(
                { assertEquals(409, error.statusCode) },
                { assertEquals(ErrorCode.EVENT_ASSIGNEE_LIMIT_EXCEEDED, error.code) },
                { verify(exactly = 0) { userScopeRepository.saveAndFlush(any()) } }
            )
        }

        @Test
        fun `already assigned member throws 409`() {
            every { userScopeRepository.saveAndFlush(any()) } throws
                constraintViolation(DatabaseConstraint.PK_USER_SCOPES)

            val error = assertThrows<StatusCodeException> {
                eventService.addAssignee(issuer, event.id, assignee.username, ScopeRole.EVT_ASSIGNEE)
            }

            assertAll(
                { assertEquals(409, error.statusCode) },
                { assertEquals(ErrorCode.MEMBER_ALREADY_ASSIGNED, error.code) }
            )
        }

        @Test
        fun `happy path saves event assignee scope`() {
            eventService.addAssignee(issuer, event.id, assignee.username, ScopeRole.EVT_ASSIGNEE)

            assertAll(
                { assertTrue(savedUserScopeSlot.isCaptured) },
                { assertEquals(assignee, savedUserScopeSlot.captured.user) },
                { assertEquals(ScopeType.EVENT, savedUserScopeSlot.captured.scopeType) },
                { assertEquals(event.id, savedUserScopeSlot.captured.scopeId) },
                { assertEquals(ScopeRole.EVT_ASSIGNEE, savedUserScopeSlot.captured.role) }
            )
        }
    }

    @Nested
    inner class AnonymousReads {
        @Test
        fun `thread events do not resolve user roles for anonymous access`() {
            every { threadRepository.findById(thread.id) } returns Optional.of(thread)
            every { permissionService.hasAccess(null, ThreadScope(thread)) } returns true
            every { eventRepository.findAllByThread(thread, any()) } returns PageImpl(listOf(event))
            every { eventRepository.getEventStats(listOf(event.id)) } returns listOf(
                EventStatsDTO(event.id, assignees = 0, attachments = 0)
            )
            every { permissionService.buildEventPermissions(null, event) } returns EventPermissions(
                update = false,
                delete = false,
                manageAssignees = false,
                manageAttachments = false
            )

            val result = eventService.getEventsByThread(null, thread.id, 0, 10)

            assertAll(
                { assertEquals(null, result.data.single().role) },
                { assertEquals(null, result.data.single().globalRole) },
                { verify(exactly = 0) { permissionService.prefetchUserRoles(any(), any(), any(), any()) } },
                { verify(exactly = 0) { permissionService.getRole(any(), any()) } },
                { verify(exactly = 0) { permissionService.getMaxRole(any()) } }
            )
        }

        @Test
        fun `anonymous event assignees use scope access check`() {
            every { permissionService.hasAccess(null, eventScope()) } returns true
            every { userScopeRepository.findAllByScopeIdAndScopeType(event.id, ScopeType.EVENT, any()) } returns PageImpl(emptyList())

            eventService.getEventAssignees(null, event.id, 0, 2)

            verify(exactly = 1) { permissionService.hasAccess(null, eventScope()) }
            verify(exactly = 1) { userScopeRepository.findAllByScopeIdAndScopeType(event.id, ScopeType.EVENT, any()) }
        }
    }

    @Nested
    inner class PatchEvent {
        @BeforeEach
        fun commonHappyStubs() {
            every { permissionService.canUpdate(issuer, any()) } returns true
            every { eventRepository.save(any()) } returnsArgument 0
            every { eventReminderPlannerService.deleteNotifications(any()) } just Runs
            every { eventReminderPlannerService.reconcileNotifications(any(), any()) } just Runs
            every { notificationService.notifyEventDueChanged(event.id, any(), any()) } just Runs
        }

        @Test
        fun `closing and reopening alerts reconciles reminders exactly once`() {
            event = event.copy(kind = EventKind.ALERT)
            every { eventRepository.findById(event.id) } returns Optional.of(event)

            eventService.patchEvent(issuer, event.id, null, null, true, null)
            assertEquals(true, event.isCompleted)
            verify(exactly = 1) { eventReminderPlannerService.deleteNotifications(event) }

            eventService.patchEvent(issuer, event.id, null, null, false, null)
            assertEquals(false, event.isCompleted)
            verify(exactly = 1) { eventReminderPlannerService.reconcileNotifications(event, any()) }
            verify(exactly = 2) { eventRepository.save(event) }
        }

        @Test
        fun `moving an alert reschedules reminders and announces the new date`() {
            event = event.copy(kind = EventKind.ALERT)
            every { eventRepository.findById(event.id) } returns Optional.of(event)
            val oldDue = event.due
            val newDue = Instant.now().plusSeconds(86400)

            eventService.patchEvent(issuer, event.id, null, null, null, newDue)

            assertEquals(newDue, event.due)
            assertEquals(false, event.isCompleted)
            verify { eventReminderPlannerService.reconcileNotifications(event, any()) }
            verify { notificationService.notifyEventDueChanged(event.id, oldDue, newDue) }
        }

        @Test
        fun `completing event deletes all scheduled notifications`() {
            eventService.patchEvent(issuer, event.id, null, null, true, null)

            assertTrue(event.isCompleted)
            verify(exactly = 1) { eventReminderPlannerService.deleteNotifications(event) }
            verify(exactly = 0) { eventReminderPlannerService.reconcileNotifications(any(), any()) }
        }

        @Test
        fun `reopening event reschedules notifications`() {
            event.isCompleted = true

            eventService.patchEvent(issuer, event.id, null, null, false, null)

            assertEquals(false, event.isCompleted)
            verify(exactly = 1) { eventReminderPlannerService.reconcileNotifications(event, any()) }
            verify(exactly = 0) { eventReminderPlannerService.deleteNotifications(any()) }
        }

        @Test
        fun `changing due date on active event reschedules notifications`() {
            val oldDue = event.due
            val newDue = Instant.now().plusSeconds(60 * 60)

            eventService.patchEvent(issuer, event.id, null, null, null, newDue)

            assertEquals(newDue, event.due)
            verify(exactly = 1) { eventReminderPlannerService.reconcileNotifications(event, any()) }
            verify(exactly = 0) { eventReminderPlannerService.deleteNotifications(any()) }
            verify(exactly = 1) { notificationService.notifyEventDueChanged(event.id, oldDue, newDue) }
        }

        @Test
        fun `changing due date on completed event does not schedule notifications`() {
            event.isCompleted = true
            val newDue = Instant.now().plusSeconds(60 * 60)

            eventService.patchEvent(issuer, event.id, null, null, null, newDue)

            assertEquals(newDue, event.due)
            verify(exactly = 0) { eventReminderPlannerService.reconcileNotifications(any(), any()) }
            verify(exactly = 0) { eventReminderPlannerService.deleteNotifications(any()) }
            verify(exactly = 0) { notificationService.notifyEventDueChanged(any(), any(), any()) }
        }

        @Test
        fun `unchanged due date does not send change notification`() {
            event.due = Instant.now().plusSeconds(60 * 60)

            eventService.patchEvent(issuer, event.id, null, null, null, event.due)

            verify(exactly = 0) { notificationService.notifyEventDueChanged(any(), any(), any()) }
        }

        @Test
        fun `invalid due date does not send change notification`() {
            assertThrows<StatusCodeException> {
                eventService.patchEvent(issuer, event.id, null, null, null, Instant.EPOCH)
            }

            verify(exactly = 0) { notificationService.notifyEventDueChanged(any(), any(), any()) }
        }

        @Test
        fun `changing due date while completing only deletes notifications`() {
            val newDue = Instant.now().plusSeconds(60 * 60)

            eventService.patchEvent(issuer, event.id, null, null, true, newDue)

            assertAll(
                { assertEquals(newDue, event.due) },
                { assertTrue(event.isCompleted) },
                { verify(exactly = 1) { eventReminderPlannerService.deleteNotifications(event) } },
                { verify(exactly = 0) { eventReminderPlannerService.reconcileNotifications(any(), any()) } },
                { verify(exactly = 0) { notificationService.notifyEventDueChanged(any(), any(), any()) } }
            )
        }

        @Test
        fun `changing due date while reopening reschedules once`() {
            event.isCompleted = true
            val oldDue = event.due
            val newDue = Instant.now().plusSeconds(60 * 60)

            eventService.patchEvent(issuer, event.id, null, null, false, newDue)

            assertAll(
                { assertEquals(newDue, event.due) },
                { assertEquals(false, event.isCompleted) },
                { verify(exactly = 1) { eventReminderPlannerService.reconcileNotifications(event, any()) } },
                { verify(exactly = 0) { eventReminderPlannerService.deleteNotifications(any()) } },
                { verify(exactly = 1) { notificationService.notifyEventDueChanged(event.id, oldDue, newDue) } }
            )
        }

        @Test
        fun `keeping active event incomplete does not duplicate notifications`() {
            eventService.patchEvent(issuer, event.id, null, null, false, null)

            verify(exactly = 0) { eventReminderPlannerService.reconcileNotifications(any(), any()) }
            verify(exactly = 0) { eventReminderPlannerService.deleteNotifications(any()) }
            verify(exactly = 0) { notificationService.notifyEventDueChanged(any(), any(), any()) }
        }
    }
}
