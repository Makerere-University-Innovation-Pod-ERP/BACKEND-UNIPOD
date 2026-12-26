-- Navi (the Multimedia officer's availability assistant): phrases it could not understand, or that the officer
-- corrected, so the language rules can be improved. Opt-in on the client, no user identity stored, purged after 90 days.
CREATE TABLE IF NOT EXISTS navi_feedback (
    id          UUID PRIMARY KEY,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actor_role  VARCHAR(40)  NOT NULL,
    outcome     VARCHAR(12)  NOT NULL CHECK (outcome IN ('MISSED', 'CORRECTED')),
    input_mode  VARCHAR(8)   NOT NULL CHECK (input_mode IN ('VOICE', 'TYPED')),
    expecting   VARCHAR(40),
    phase       VARCHAR(40),
    phrase      VARCHAR(300) NOT NULL,
    correction  VARCHAR(300)
);

CREATE INDEX IF NOT EXISTS ix_navi_feedback_created_at ON navi_feedback (created_at DESC);
