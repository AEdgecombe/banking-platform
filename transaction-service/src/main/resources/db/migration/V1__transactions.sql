-- transaction-service owns the transactions schema. Everything here is built from events that
-- account-service publishes through its outbox.

-- One line of an account's history. id is account-service's transactionId.
CREATE TABLE transactions.account_transaction (
    id             UUID          PRIMARY KEY,
    account_id     UUID          NOT NULL,
    owner_id       UUID,
    type           TEXT          NOT NULL CHECK (type IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER_IN', 'TRANSFER_OUT')),
    amount         NUMERIC(19,2) NOT NULL CHECK (amount > 0),
    balance_after  NUMERIC(19,2) NOT NULL,
    transfer_id    UUID,
    created_at     TIMESTAMPTZ   NOT NULL
);

CREATE INDEX account_transaction_account_created_idx
    ON transactions.account_transaction (account_id, created_at DESC);

-- Who owns which account, so access can be checked without calling account-service.
-- owner_id is null for accounts opened before logins existed (admins only).
CREATE TABLE transactions.account_owner (
    account_id  UUID  PRIMARY KEY,
    owner_id    UUID
);

-- Delivery is at least once. An event ID in here has been handled and is skipped if it
-- arrives again.
CREATE TABLE transactions.processed_event (
    event_id      UUID         PRIMARY KEY,
    processed_at  TIMESTAMPTZ  NOT NULL
);
