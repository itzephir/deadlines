package xyz.om3lette.deadlines_api.services.integration.outboxHandler.impl

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import xyz.om3lette.deadlines_api.data.integration.bot.enums.Messenger
import xyz.om3lette.deadlines_api.data.notifications.event.NotificationEvent
import xyz.om3lette.deadlines_api.data.outbox.enums.ProcessResult
import xyz.om3lette.deadlines_api.services.integration.kafka.NotificationProducer
import xyz.om3lette.deadlines_api.services.integration.outboxHandler.OutboxHandler
import java.util.concurrent.TimeUnit


@Component
class EventNotificationHandler(
    private val notificationProducer: NotificationProducer
) : OutboxHandler {
    override val topic: String = "private.integration.notifications"

    private val logger = LoggerFactory.getLogger(EventNotificationHandler::class.java)

    private val mapper = JsonMapper.builder()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .build()

    override fun handle(messenger: Messenger, payload: JsonNode): ProcessResult {
        return try {
            notificationProducer.sendToMessenger(
                messenger,
                mapper.treeToValue(payload, NotificationEvent::class.java)
            ).get(10, TimeUnit.SECONDS)
            ProcessResult.SUCCESS
        } catch (e: Exception) {
            logger.error("Failed to send notification: $e")
            ProcessResult.RETRY
        }
    }
}
