-- Week 5: logins. Users get their own schema, like accounts and transactions, ready for the
-- User service in week 6.
CREATE SCHEMA IF NOT EXISTS users;

CREATE TABLE users.app_user (
    id             UUID         PRIMARY KEY,
    username       TEXT         NOT NULL UNIQUE,  -- stored lowercase
    password_hash  TEXT         NOT NULL,         -- BCrypt
    role           TEXT         NOT NULL CHECK (role IN ('CUSTOMER', 'ADMIN')),
    created_at     TIMESTAMPTZ  NOT NULL
);
