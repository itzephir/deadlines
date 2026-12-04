from pathlib import Path
from unittest.mock import Mock

import pytest
from pydantic import TypeAdapter

from common.application.enums import Language
from common.infrastructure.i18n.translator import I18nTranslator
from common.infrastructure.kafka.enums.event_kind import EventKind
from common.infrastructure.kafka.notification_presentation import (
    NOTIFICATION_PRESENTATIONS,
)
from common.infrastructure.kafka.notification_renderer import render_notification
from common.infrastructure.kafka.schemas.notification_event import Notification

ADAPTER = TypeAdapter(Notification)


def payload(kind="ALERT", **fields):
    return {
        "type": "EVENT_REMINDER",
        "chatId": 1,
        "language": "EN",
        "timeZone": "Europe/Moscow",
        "organization": {"id": 2, "title": "Team"},
        "thread": {"id": 3, "title": "Releases"},
        "event": {
            "id": 4,
            "title": "Release day",
            "due": "2026-12-01T12:00:00Z",
            "kind": kind,
        },
        "timeRemaining": 5,
        **fields,
    }


@pytest.fixture
def translator(monkeypatch):
    monkeypatch.setattr(
        "common.infrastructure.i18n.translator.TRANSLATIONS_PATH",
        Path(__file__).parents[4] / "translations",
    )
    return Mock(wraps=I18nTranslator(Language.EN, "Deadlines"))


@pytest.mark.parametrize("kind", list(EventKind))
@pytest.mark.parametrize("remaining", [0, 1, 2, 3, 4, 5])
def test_reminders_select_the_kind_and_time_specific_template(
    translator, kind, remaining
):
    event = ADAPTER.validate_python(payload(kind=kind, timeRemaining=remaining))
    text = render_notification(event, translator)
    presentation = NOTIFICATION_PRESENTATIONS[kind]
    body_key = presentation.occurred if remaining == 5 else presentation.upcoming

    assert translator.translate.call_args_list[0].args[0] == presentation.header
    assert translator.translate.call_args_list[-1].args[0] == body_key
    assert (
        translator.translate.call_args_list[-1].kwargs["due"]
        == "15:00 01.12.2026 UTC+03:00"
    )
    assert "Release day" in text


@pytest.mark.parametrize("kind", list(EventKind))
def test_date_changes_format_both_dates_in_the_chat_time_zone(translator, kind):
    event = ADAPTER.validate_python(
        payload(
            kind=kind,
            type="EVENT_DUE_CHANGED",
            oldDue="2026-11-30T12:00:00Z",
            newDue="2026-12-01T12:00:00Z",
        )
    )
    render_notification(event, translator)

    translator.translate.assert_any_call(
        NOTIFICATION_PRESENTATIONS[kind].date_changed,
        Language.EN,
        old_due="15:00 30.11.2026 UTC+03:00",
        new_due="15:00 01.12.2026 UTC+03:00",
    )


@pytest.mark.parametrize("field", ["event", "deadline"])
@pytest.mark.parametrize(
    "legacy_type,canonical_type",
    [
        (None, "EVENT_REMINDER"),
        ("DEADLINE_REMINDER", "EVENT_REMINDER"),
        ("EVENT_REMINDER", "EVENT_REMINDER"),
        ("DEADLINE_DUE_CHANGED", "EVENT_DUE_CHANGED"),
        ("EVENT_DUE_CHANGED", "EVENT_DUE_CHANGED"),
    ],
)
def test_legacy_and_current_messages_normalize_to_event_payloads(
    field, legacy_type, canonical_type
):
    value = payload()
    value[field] = value.pop("event")
    if legacy_type is None:
        value.pop("type")
        value[field].pop("kind")
    else:
        value["type"] = legacy_type
    if canonical_type == "EVENT_DUE_CHANGED":
        value.update(oldDue="2026-11-30T12:00:00Z", newDue="2026-12-01T12:00:00Z")

    event = ADAPTER.validate_python(value)
    wire = event.model_dump(mode="json", by_alias=True)

    assert event.type == canonical_type
    assert event.event.id == 4
    assert "event" in wire
    assert "deadline" not in wire
    assert wire["type"] == canonical_type
    if legacy_type is None:
        assert event.event.kind is EventKind.DEADLINE


def test_unknown_kind_is_rejected():
    with pytest.raises(ValueError):
        ADAPTER.validate_python(payload(kind="UNKNOWN"))


def test_unknown_notification_type_is_rejected():
    with pytest.raises(ValueError):
        ADAPTER.validate_python(payload(type="UNKNOWN"))


def test_all_event_kinds_have_notification_presentations():
    assert set(NOTIFICATION_PRESENTATIONS) == set(EventKind)
