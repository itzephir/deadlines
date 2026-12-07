-- Add important-date events and migrate the existing deadline scope in one step.
ALTER TABLE deadlines
    ADD COLUMN kind varchar(16) NOT NULL DEFAULT 'DEADLINE',
    ADD CONSTRAINT ck_deadlines_kind CHECK (kind IN ('DEADLINE', 'ALERT'));

ALTER TABLE user_scopes
    DROP CONSTRAINT ck_user_scopes_scope_type,
    DROP CONSTRAINT ck_user_scopes_role_compatibility;
ALTER TABLE chat_subscriptions DROP CONSTRAINT ck_chat_subscriptions_scope_type;

CREATE OR REPLACE FUNCTION validate_polymorphic_scope_target()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    CASE NEW.scope_type
        WHEN 'ORG' THEN
            PERFORM 1 FROM organizations WHERE id = NEW.scope_id FOR KEY SHARE;
        WHEN 'THR' THEN
            PERFORM 1 FROM threads WHERE id = NEW.scope_id FOR KEY SHARE;
        WHEN 'EVT' THEN
            PERFORM 1 FROM deadlines WHERE id = NEW.scope_id FOR KEY SHARE;
        ELSE
            RAISE EXCEPTION USING
                ERRCODE = '23514',
                MESSAGE = format('invalid scope type %L', NEW.scope_type);
    END CASE;

    IF NOT FOUND THEN
        RAISE EXCEPTION USING
            ERRCODE = '23503',
            MESSAGE = format(
                'insert or update on table %I violates polymorphic scope foreign key: %s %s does not exist',
                TG_TABLE_NAME, NEW.scope_type, NEW.scope_id
            );
    END IF;
    RETURN NEW;
END;
$$;

UPDATE user_scopes
SET scope_type = 'EVT', role = 'EVT_ASSIGNEE'
WHERE scope_type = 'DDL';
UPDATE chat_subscriptions SET scope_type = 'EVT' WHERE scope_type = 'DDL';

ALTER TABLE user_scopes
    ADD CONSTRAINT ck_user_scopes_scope_type CHECK (scope_type IN ('ORG', 'THR', 'EVT')),
    ADD CONSTRAINT ck_user_scopes_role_compatibility CHECK (
        (scope_type = 'ORG' AND role IN ('ORG_MEMBER', 'ORG_ADMIN', 'ORG_OWNER'))
        OR (scope_type = 'THR' AND role IN ('THR_ASSIGNEE', 'THR_ADMIN', 'THR_OWNER'))
        OR (scope_type = 'EVT' AND role = 'EVT_ASSIGNEE')
    );
ALTER TABLE chat_subscriptions
    ADD CONSTRAINT ck_chat_subscriptions_scope_type CHECK (scope_type IN ('ORG', 'THR', 'EVT'));

DROP TRIGGER trg_deadlines_cleanup_scope_targets ON deadlines;
CREATE TRIGGER trg_events_cleanup_scope_targets
AFTER DELETE ON deadlines
FOR EACH ROW EXECUTE FUNCTION cleanup_polymorphic_scope_targets('EVT');

ALTER TABLE notification_outbox DROP CONSTRAINT ck_notification_outbox_source;
UPDATE notification_outbox SET source = CASE source
    WHEN 'DDL_EXPIRATION' THEN 'EVT_EXPIRATION'
    WHEN 'DDL_DUE_CHANGED' THEN 'EVT_DUE_CHANGED'
    ELSE source
END;
ALTER TABLE notification_outbox
    ADD CONSTRAINT ck_notification_outbox_source CHECK (source IN ('EVT_EXPIRATION', 'EVT_DUE_CHANGED'));

-- Convert persisted notification payloads before the typed publisher reads them.
-- Messages already in Kafka are normalized independently by the bot consumers.
UPDATE notification_outbox
SET payload = (payload - 'deadline') || jsonb_build_object(
    'type', CASE payload->>'type'
        WHEN 'DEADLINE_REMINDER' THEN 'EVENT_REMINDER'
        WHEN 'DEADLINE_DUE_CHANGED' THEN 'EVENT_DUE_CHANGED'
        ELSE COALESCE(payload->>'type', CASE source
            WHEN 'EVT_DUE_CHANGED' THEN 'EVENT_DUE_CHANGED'
            ELSE 'EVENT_REMINDER'
        END)
    END,
    'event', COALESCE(payload->'event', payload->'deadline') || jsonb_build_object(
        'kind', COALESCE(payload#>'{event,kind}', payload#>'{deadline,kind}', '"DEADLINE"'::jsonb)
    ),
    'timeZone', COALESCE(payload->'timeZone', '"Etc/UTC"'::jsonb)
)
WHERE topic = 'private.integration.notifications'
    AND (payload ? 'event' OR payload ? 'deadline');

DROP VIEW deadline_notification_recipients;
CREATE VIEW event_notification_recipients AS
SELECT
    e.id AS event_id,
    e.title AS event_title,
    e.due,
    e.is_completed,
    t.id AS thread_id,
    t.title AS thread_title,
    o.id AS organization_id,
    o.title AS organization_title,
    c.id AS chat_id,
    c.messenger_chat_id,
    c.messenger,
    c.language,
    c.time_zone,
    e.kind
FROM deadlines e
JOIN threads t ON t.id = e.thread_id
JOIN organizations o ON o.id = t.organization_id
JOIN LATERAL (
    SELECT cs.chat_id FROM chat_subscriptions cs
    WHERE cs.scope_type = 'EVT' AND cs.scope_id = e.id
    UNION
    SELECT cs.chat_id FROM chat_subscriptions cs
    WHERE cs.scope_type = 'THR' AND cs.scope_id = t.id
    UNION
    SELECT cs.chat_id FROM chat_subscriptions cs
    WHERE cs.scope_type = 'ORG' AND cs.scope_id = o.id
) subscriptions ON true
JOIN chats c ON c.id = subscriptions.chat_id;
