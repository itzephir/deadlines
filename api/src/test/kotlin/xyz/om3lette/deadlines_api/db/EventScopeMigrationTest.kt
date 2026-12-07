package xyz.om3lette.deadlines_api.db

import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import org.springframework.test.context.ActiveProfiles
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import xyz.om3lette.deadlines_api.config.TestInfraMocks
import xyz.om3lette.deadlines_api.data.integration.bot.enums.Language
import xyz.om3lette.deadlines_api.data.notifications.enums.TimeRemaining
import xyz.om3lette.deadlines_api.data.notifications.event.*
import xyz.om3lette.deadlines_api.data.scopes.event.model.EventKind
import xyz.om3lette.deadlines_api.data.scopes.userScope.enums.ScopeType
import java.time.Instant
import javax.sql.DataSource
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@SpringBootTest
@Tag("testcontainers")
@ActiveProfiles("test")
@Import(TestInfraMocks::class, TestDatabaseConfig::class)
class EventScopeMigrationTest {
    @Autowired private lateinit var dataSource: DataSource
    private val mapper = JsonMapper.builder().build()
    private val reminder = EventReminderNotification(
        60, "Europe/Moscow", Language.EN,
        RawEvent(4, Instant.parse("2026-12-08T12:00:00Z"), "Launch"),
        TimeRemaining.ONE_DAY, RawOrganization(2, "Team"), RawThread(3, "Releases")
    )
    private val dueChanged = EventDateChangedNotification(
        reminder.chatId, reminder.timeZone, reminder.language, reminder.event,
        reminder.event.due.minusSeconds(86400), reminder.event.due,
        reminder.organization, reminder.thread
    )

    private fun legacy(notification: NotificationEvent, type: String?, omitTimeZone: Boolean = false): ObjectNode {
        val json = mapper.valueToTree<ObjectNode>(notification)
        val event = json.remove("event") as ObjectNode
        event.remove("kind")
        json.set("deadline", event)
        if (type == null) json.remove("type") else json.put("type", type)
        if (omitTimeZone) json.remove("timeZone")
        return json
    }

    @Test
    fun `one V6 upgrade preserves V5 data and makes queued notifications readable by the typed publisher`() {
        dataSource.connection.use { connection ->
            val source = SingleConnectionDataSource(connection, true)
            val jdbc = JdbcTemplate(source)
            val schema = "event_scope_upgrade"
            jdbc.execute("CREATE SCHEMA $schema")
            jdbc.execute("SET search_path TO $schema, public")
            try {
                Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema)
                    .target("5").load().migrate()
                DatabaseObjectBuilder.insertUser(jdbc, 1, "scope-upgrade-user")
                DatabaseObjectBuilder.insertOrganization(jdbc, 2)
                DatabaseObjectBuilder.insertThread(jdbc, 3, 2)
                DatabaseObjectBuilder.insertEvent(jdbc, 4, 3)
                DatabaseObjectBuilder.insertBot(jdbc, 5, 50)
                DatabaseObjectBuilder.insertChat(jdbc, 6, 60, 5)
                jdbc.update("INSERT INTO user_scopes VALUES (1, 'DDL', 4, 'DDL_ASSIGNEE', now())")
                jdbc.update("INSERT INTO chat_subscriptions VALUES (6, 'DDL', 4, now())")

                val alert = reminder.copy(event = reminder.event.copy(kind = EventKind.ALERT))
                val payloads = listOf(
                    legacy(reminder, "DEADLINE_REMINDER") to reminder,
                    legacy(reminder, null, omitTimeZone = true) to reminder.copy(timeZone = "Etc/UTC"),
                    legacy(dueChanged, "DEADLINE_DUE_CHANGED") to dueChanged,
                    legacy(dueChanged, null, omitTimeZone = true) to dueChanged.copy(timeZone = "Etc/UTC"),
                    mapper.valueToTree<ObjectNode>(alert) to alert,
                    mapper.valueToTree<ObjectNode>(alert).also { json ->
                        json.set("deadline", json.remove("event"))
                    } to alert
                )
                payloads.forEach { (payload, notification) ->
                    val outboxSource = if (notification is EventDateChangedNotification) "DDL_DUE_CHANGED" else "DDL_EXPIRATION"
                    jdbc.update("""
                        INSERT INTO notification_outbox
                            (source, messenger, priority, topic, payload, available_at, status, retries)
                        VALUES (?, 'TELEGRAM', 100, 'private.integration.notifications', CAST(? AS jsonb), now(), 'P', 0)
                    """.trimIndent(), outboxSource, mapper.writeValueAsString(payload))
                }
                jdbc.update("""
                    INSERT INTO notification_outbox
                        (source, messenger, priority, topic, payload, available_at, status, retries)
                    VALUES ('DDL_EXPIRATION', 'TELEGRAM', 100, 'unrelated.topic', '{"untouched":true}', now(), 'P', 0)
                """.trimIndent())

                val migration = Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema)
                    .load().migrate()

                assertEquals(1, migration.migrationsExecuted)
                assertEquals("EVT", jdbc.queryForObject("SELECT scope_type FROM user_scopes", String::class.java))
                assertEquals("EVT_ASSIGNEE", jdbc.queryForObject("SELECT role FROM user_scopes", String::class.java))
                assertEquals("EVT", jdbc.queryForObject("SELECT scope_type FROM chat_subscriptions", String::class.java))
                assertEquals("DEADLINE", jdbc.queryForObject("SELECT kind FROM deadlines WHERE id = 4", String::class.java))
                assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM event_notification_recipients", Int::class.java))
                val migrated = jdbc.queryForList("""
                    SELECT payload::text FROM notification_outbox
                    WHERE topic = 'private.integration.notifications' ORDER BY id
                """.trimIndent(), String::class.java)
                assertEquals(payloads.map { it.second }, migrated.map { mapper.readValue(it, NotificationEvent::class.java) })
                migrated.forEach { assertFalse(mapper.readTree(it).has("deadline")) }
                assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM notification_outbox WHERE source = 'EVT_DUE_CHANGED'", Int::class.java))
                assertEquals(5, jdbc.queryForObject("SELECT count(*) FROM notification_outbox WHERE source = 'EVT_EXPIRATION'", Int::class.java))
                assertEquals(
                    mapper.readTree("""{"untouched":true}"""),
                    mapper.readTree(requireNotNull(jdbc.queryForObject("SELECT payload::text FROM notification_outbox WHERE topic = 'unrelated.topic'", String::class.java)))
                )

                jdbc.update("UPDATE deadlines SET kind = 'ALERT', is_completed = true WHERE id = 4")
                assertThrows<DataIntegrityViolationException> {
                    DatabaseObjectBuilder.insertChatSubscription(jdbc, 6, ScopeType.EVENT, 999)
                }
                jdbc.update("DELETE FROM deadlines WHERE id = 4")
                assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM user_scopes", Int::class.java))
                assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM chat_subscriptions", Int::class.java))
            } finally {
                jdbc.execute("SET search_path TO public")
                jdbc.execute("DROP SCHEMA $schema CASCADE")
            }
        }
    }
}
