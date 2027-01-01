-- V9.1: email verification (ADR-002). Tokens that are emailed to a user and work once, and a flag
-- that always says whether the user's email address is confirmed.

CREATE TABLE user_tokens (
    id         UUID        PRIMARY KEY DEFAULT uuid_generate_v4(),
    user_id    UUID        NOT NULL,
    -- What the token is for. It can't be used for anything else.
    purpose    VARCHAR(20) NOT NULL,
    -- SHA-256 of the token in the email, in lower-case hex. The token itself is never stored.
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_user_tokens_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uk_user_tokens_hash UNIQUE (token_hash),
    -- A new token replaces the one before, so an older email can't still be used.
    CONSTRAINT uk_user_tokens_user_purpose UNIQUE (user_id, purpose),
    CONSTRAINT chk_user_tokens_hash CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_user_tokens_purpose CHECK (purpose IN ('VERIFY_EMAIL', 'RESET_PASSWORD'))
);

-- Until now every account was saved as verified. Those stay as they are.
UPDATE users SET is_verified = FALSE WHERE is_verified IS NULL;
ALTER TABLE users ALTER COLUMN is_verified SET NOT NULL;
