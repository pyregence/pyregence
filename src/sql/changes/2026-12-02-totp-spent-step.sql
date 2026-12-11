-- The last authenticator time step each account spent, so a code works once (RFC 6238 section 5.2).
ALTER TABLE user_totp ADD COLUMN spent_step BIGINT DEFAULT NULL;
