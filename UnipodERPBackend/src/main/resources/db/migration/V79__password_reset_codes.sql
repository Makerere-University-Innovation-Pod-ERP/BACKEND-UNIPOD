-- One-time 6-digit codes for "forgot password". One live code per account: asking again replaces it.
-- Only a bcrypt hash is kept. attempts counts wrong guesses; the service deletes the row at the limit.
CREATE TABLE password_reset_code (
    user_id    UUID PRIMARY KEY REFERENCES api_users (id) ON DELETE CASCADE,
    code_hash  VARCHAR(100) NOT NULL,
    attempts   INTEGER      NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ  NOT NULL,
    expires_at TIMESTAMPTZ  NOT NULL
);
