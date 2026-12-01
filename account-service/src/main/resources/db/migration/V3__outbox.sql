-- Transactional outbox. Rows are written in the same transaction as the balance change, so an
-- event exists if and only if the change committed. OutboxRelay delivers them afterwards.
-- One row per destination, so a slow receiver never holds up the others.
CREATE TABLE accounts.outbox_event (
    id               UUID         PRIMARY KEY,   -- per destination row
    event_id         UUID         NOT NULL,      -- the same for every destination; receivers dedupe on it
    destination      TEXT         NOT NULL,
    event_type       TEXT         NOT NULL,
    payload          JSONB        NOT NULL,
    request_id       TEXT,
    created_at       TIMESTAMPTZ  NOT NULL,
    sent_at          TIMESTAMPTZ,
    attempts         INT          NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMPTZ  NOT NULL,
    last_error       TEXT
);

CREATE INDEX outbox_event_pending_idx ON accounts.outbox_event (next_attempt_at) WHERE sent_at IS NULL;
