LEGACY_NOTIFICATION_TYPES = {
    "DEADLINE_REMINDER": "EVENT_REMINDER",
    "DEADLINE_DUE_CHANGED": "EVENT_DUE_CHANGED",
}


def canonical_notification_type(value: str) -> str:
    return LEGACY_NOTIFICATION_TYPES.get(value, value)
