from datetime import datetime
from typing import Literal

from common.infrastructure.kafka.schemas.base_notification_event import (
    BaseNotificationEvent,
)


class EventDateChangedNotification(BaseNotificationEvent):
    type: Literal["EVENT_DUE_CHANGED"] = "EVENT_DUE_CHANGED"
    old_due: datetime
    new_due: datetime
