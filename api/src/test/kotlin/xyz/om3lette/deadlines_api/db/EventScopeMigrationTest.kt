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
import xyz.om3lette.deadlines_api.config.TestInfraMocks
import xyz.om3lette.deadlines_api.data.scopes.userScope.enums.ScopeType
import javax.sql.DataSource
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@SpringBootTest
@Tag("testcontainers")
@ActiveProfiles("test")
@Import(TestInfraMocks::class, TestDatabaseConfig::class)
class EventScopeMigrationTest {
    @Autowired private lateinit var dataSource: DataSource

    @Test
    fun `V6 memberships subscriptions and queued payloads survive the EVT migration`() {
        dataSource.connection.use { connection ->
            val source = SingleConnectionDataSource(connection, true)
            val jdbc = JdbcTemplate(source)
            val schema = "event_scope_upgrade"
            jdbc.execute("CREATE SCHEMA $schema")
            jdbc.execute("SET search_path TO $schema, public")
            try {
                Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema)
                    .target("6").load().migrate()
                DatabaseObjectBuilder.insertUser(jdbc, 1, "scope-upgrade-user")
                DatabaseObjectBuilder.insertOrganization(jdbc, 2)
                DatabaseObjectBuilder.insertThread(jdbc, 3, 2)
                DatabaseObjectBuilder.insertEvent(jdbc, 4, 3)
                DatabaseObjectBuilder.insertBot(jdbc, 5, 50)
                DatabaseObjectBuilder.insertChat(jdbc, 6, 60, 5)
                jdbc.update("UPDATE deadlines SET kind = 'ALERT' WHERE id = 4")
                jdbc.update("INSERT INTO user_scopes VALUES (1, 'DDL', 4, 'DDL_ASSIGNEE', now())")
                jdbc.update("INSERT INTO chat_subscriptions VALUES (6, 'DDL', 4, now())")
                jdbc.update("""
                    INSERT INTO notification_outbox
                        (source, messenger, priority, topic, payload, available_at, status, retries)
                    VALUES ('DDL_DUE_CHANGED', 'TELEGRAM', 100, 'private.integration.notifications',
                        '{"type":"DEADLINE_DUE_CHANGED","deadline":{"id":4}}', now(), 'P', 0)
                """.trimIndent())

                val migration = Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema)
                    .load().migrate()

                assertEquals(1, migration.migrationsExecuted)
                assertEquals("EVT", jdbc.queryForObject("SELECT scope_type FROM user_scopes", String::class.java))
                assertEquals("EVT_ASSIGNEE", jdbc.queryForObject("SELECT role FROM user_scopes", String::class.java))
                assertEquals("EVT", jdbc.queryForObject("SELECT scope_type FROM chat_subscriptions", String::class.java))
                assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM event_notification_recipients", Int::class.java))
                assertEquals("EVT_DUE_CHANGED", jdbc.queryForObject("SELECT source FROM notification_outbox", String::class.java))
                assertTrue(jdbc.queryForObject("SELECT payload ? 'deadline' FROM notification_outbox", Boolean::class.java)!!)

                // Closing an alert is valid, and event foreign-key/cleanup triggers still work.
                jdbc.update("UPDATE deadlines SET is_completed = true WHERE id = 4")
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
