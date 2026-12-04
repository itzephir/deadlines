from typing import Annotated, Literal

from pydantic import Discriminator, Tag

from common.infrastructure.kafka.enums.time_remaining import TimeRemaining
from common.infrastructure.kafka.notification_types import canonical_notification_type
from common.infrastructure.kafka.schemas.base_notification_event import (
    BaseNotificationEvent,
)
from common.infrastructure.kafka.schemas.event_date_changed_notification import (
    EventDateChangedNotification,
)


class EventReminderNotification(BaseNotificationEvent):
    type: Literal["EVENT_REMINDER"] = "EVENT_REMINDER"
    time_remaining: TimeRemaining


def _notification_type(value: object) -> str | None:
    if isinstance(value, dict):
        # Older messages have a legacy type or no discriminator at all.
        return canonical_notification_type(value.get("type", "EVENT_REMINDER"))
    return getattr(value, "type", None)


type Notification = Annotated[
    Annotated[EventReminderNotification, Tag("EVENT_REMINDER")]
    | Annotated[EventDateChangedNotification, Tag("EVENT_DUE_CHANGED")],
    Discriminator(_notification_type),
]
