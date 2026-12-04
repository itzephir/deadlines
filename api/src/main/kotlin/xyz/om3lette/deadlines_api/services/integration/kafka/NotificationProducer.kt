package xyz.om3lette.deadlines_api.services.integration.kafka

import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Service
import tools.jackson.databind.JsonNode
import xyz.om3lette.deadlines_api.services.BaseProducer

@Service
class NotificationProducer(
    notificationKafkaTemplate: KafkaTemplate<String, JsonNode>
) : BaseProducer<JsonNode>("private.integration.notifications", notificationKafkaTemplate)
