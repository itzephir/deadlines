package xyz.om3lette.deadlines_api.services.integration

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.springframework.kafka.support.SendResult
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import xyz.om3lette.deadlines_api.data.integration.bot.enums.Language
import xyz.om3lette.deadlines_api.data.integration.bot.enums.Messenger
import xyz.om3lette.deadlines_api.data.notifications.enums.TimeRemaining
import xyz.om3lette.deadlines_api.data.notifications.event.*
import xyz.om3lette.deadlines_api.data.outbox.enums.ProcessResult
import xyz.om3lette.deadlines_api.services.integration.kafka.NotificationProducer
import xyz.om3lette.deadlines_api.services.integration.outboxHandler.impl.EventNotificationHandler
import java.time.Instant
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals

class EventNotificationHandlerTest {
    private val mapper = JsonMapper.builder().build()
    private val reminder = EventReminderNotification(
        42, "Europe/Moscow", Language.EN,
        RawEvent(1, Instant.parse("2026-12-08T12:00:00Z"), "Launch"),
        TimeRemaining.ONE_DAY, RawOrganization(2, "Team"), RawThread(3, "Releases")
    )

    @Test
    fun `both outbox variants are decoded and sent as typed notification events`() {
        val notifications = listOf(
            reminder,
            EventDateChangedNotification(
                reminder.chatId, reminder.timeZone, reminder.language, reminder.event,
                reminder.event.due.minusSeconds(86400), reminder.event.due,
                reminder.organization, reminder.thread
            )
        )
        val producer = mockk<NotificationProducer>()
        every { producer.sendToMessenger(any(), any()) } returns
            CompletableFuture.completedFuture(mockk<SendResult<String, NotificationEvent>>())
        val handler = EventNotificationHandler(producer)

        notifications.forEach { notification ->
            val payload = mapper.valueToTree<JsonNode>(notification)
            assertEquals(ProcessResult.SUCCESS, handler.handle(Messenger.TELEGRAM, payload))
            verify(exactly = 1) { producer.sendToMessenger(Messenger.TELEGRAM, notification) }
        }
    }

    @Test
    fun `an unknown discriminator never reaches the typed producer`() {
        val producer = mockk<NotificationProducer>()
        val payload = mapper.readTree("""{"type":"UNKNOWN","event":{"id":4}}""")

        assertEquals(ProcessResult.RETRY, EventNotificationHandler(producer).handle(Messenger.TELEGRAM, payload))
        verify(exactly = 0) { producer.sendToMessenger(any(), any()) }
    }

    @Test
    fun `an incomplete notification never reaches the typed producer`() {
        val producer = mockk<NotificationProducer>()
        val payload = mapper.readTree("""{"type":"EVENT_REMINDER","event":{"id":4}}""")

        assertEquals(ProcessResult.RETRY, EventNotificationHandler(producer).handle(Messenger.TELEGRAM, payload))
        verify(exactly = 0) { producer.sendToMessenger(any(), any()) }
    }

    @Test
    fun `a failed typed delivery is retried`() {
        val producer = mockk<NotificationProducer>()
        every { producer.sendToMessenger(any(), any()) } returns
            CompletableFuture.failedFuture(IllegalStateException("Kafka unavailable"))

        assertEquals(
            ProcessResult.RETRY,
            EventNotificationHandler(producer).handle(Messenger.TELEGRAM, mapper.valueToTree(reminder))
        )
        verify(exactly = 1) { producer.sendToMessenger(Messenger.TELEGRAM, reminder) }
    }
}
