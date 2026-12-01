-- user-service owns the users schema and nothing else.
CREATE TABLE users.app_user (
    id             UUID         PRIMARY KEY,
    username       TEXT         NOT NULL UNIQUE,  -- stored lowercase
    password_hash  TEXT         NOT NULL,         -- BCrypt
    role           TEXT         NOT NULL CHECK (role IN ('CUSTOMER', 'ADMIN')),
    created_at     TIMESTAMPTZ  NOT NULL
);
