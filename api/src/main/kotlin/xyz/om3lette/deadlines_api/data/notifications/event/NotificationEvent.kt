package xyz.om3lette.deadlines_api.data.notifications.event

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo

@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    property = "type"
)
@JsonSubTypes(
    JsonSubTypes.Type(value = EventReminderNotification::class, name = "EVENT_REMINDER"),
    JsonSubTypes.Type(value = EventDateChangedNotification::class, name = "EVENT_DUE_CHANGED")
)
sealed interface NotificationEvent
