package xyz.om3lette.deadlines_api.services.integration

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import xyz.om3lette.deadlines_api.data.integration.bot.enums.Messenger
import xyz.om3lette.deadlines_api.data.outbox.enums.ProcessResult
import xyz.om3lette.deadlines_api.services.integration.kafka.NotificationProducer
import xyz.om3lette.deadlines_api.services.integration.outboxHandler.impl.EventNotificationHandler
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals

class EventNotificationHandlerTest {
    @Test
    fun `queued legacy messages are forwarded without API-side decoding or renaming`() {
        val producer = mockk<NotificationProducer>()
        every { producer.sendToMessenger(any(), any()) } returns CompletableFuture.completedFuture(null)
        val payload = JsonMapper.builder().build().readTree("""{"type":"DEADLINE_REMINDER","deadline":{"id":4}}""")

        assertEquals(ProcessResult.SUCCESS, EventNotificationHandler(producer).handle(Messenger.TELEGRAM, payload))
        verify(exactly = 1) { producer.sendToMessenger(Messenger.TELEGRAM, payload) }
    }
}
