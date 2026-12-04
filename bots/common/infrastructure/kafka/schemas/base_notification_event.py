from datetime import datetime

from pydantic import AliasChoices, Field, model_validator

from common.application.enums import Language
from common.infrastructure.kafka.enums.event_kind import EventKind
from common.infrastructure.kafka.notification_types import canonical_notification_type
from common.infrastructure.kafka.schemas.base_kafka_event import BaseKafkaEvent


class RawEntityPayload(BaseKafkaEvent):
    id: int
    title: str


class EventPayload(BaseKafkaEvent):
    id: int
    title: str
    due: datetime
    kind: EventKind = EventKind.DEADLINE


class BaseNotificationEvent(BaseKafkaEvent):
    chat_id: int
    language: Language
    organization: RawEntityPayload
    thread: RawEntityPayload
    event: EventPayload = Field(validation_alias=AliasChoices("event", "deadline"))
    time_zone: str = "Etc/UTC"

    @model_validator(mode="before")
    @classmethod
    def normalize_legacy_notification(cls, value):
        if isinstance(value, dict) and isinstance(value.get("type"), str):
            return {**value, "type": canonical_notification_type(value["type"])}
        return value
