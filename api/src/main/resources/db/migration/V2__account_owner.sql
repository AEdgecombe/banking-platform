-- Week 5: accounts belong to the user who opened them.
-- Nullable: accounts opened before logins have no owner and only an ADMIN can see them.
-- No foreign key to users.app_user, for the same reason as account_transaction: after week 6
-- the two tables belong to different services.
ALTER TABLE accounts.account ADD COLUMN owner_id UUID;
CREATE INDEX account_owner_idx ON accounts.account (owner_id);
