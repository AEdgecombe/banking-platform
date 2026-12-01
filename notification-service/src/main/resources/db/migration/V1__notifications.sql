-- notification-service owns the notifications schema.
CREATE TABLE notifications.notification (
    id          UUID         PRIMARY KEY,
    user_id     UUID         NOT NULL,
    message     TEXT         NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL
);

CREATE INDEX notification_user_created_idx ON notifications.notification (user_id, created_at DESC);

-- Delivery is at least once; a handled event ID is skipped if it arrives again.
CREATE TABLE notifications.processed_event (
    event_id      UUID         PRIMARY KEY,
    processed_at  TIMESTAMPTZ  NOT NULL
);
