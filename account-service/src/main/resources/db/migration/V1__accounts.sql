-- account-service owns the accounts schema and nothing else.
CREATE TABLE accounts.account (
    id          UUID          PRIMARY KEY,
    owner_name  TEXT          NOT NULL,
    balance     NUMERIC(19,2) NOT NULL CHECK (balance >= 0),  -- backstop for the no-overdraft rule
    created_at  TIMESTAMPTZ   NOT NULL
);
