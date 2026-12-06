-- Optional links from training / mentorship / booking records to real submitter accounts.
-- All columns are nullable so existing free-text records and walk-ins keep working unchanged.

ALTER TABLE mentorship_follow_ups
    ADD COLUMN mentee_user_id UUID,
    ADD CONSTRAINT fk_mentorship_follow_ups_mentee_user
        FOREIGN KEY (mentee_user_id) REFERENCES api_users (id) ON DELETE SET NULL;

CREATE INDEX ix_mentorship_follow_ups_mentee_user
    ON mentorship_follow_ups (mentee_user_id)
    WHERE mentee_user_id IS NOT NULL;

ALTER TABLE training_participants
    ADD COLUMN submitter_id UUID,
    ADD CONSTRAINT fk_training_participants_submitter
        FOREIGN KEY (submitter_id) REFERENCES api_users (id) ON DELETE SET NULL;

CREATE INDEX ix_training_participants_submitter
    ON training_participants (submitter_id)
    WHERE submitter_id IS NOT NULL;

-- One submitter holds at most one live seat in a session.
CREATE UNIQUE INDEX uq_training_participants_active_submitter
    ON training_participants (session_id, submitter_id)
    WHERE submitter_id IS NOT NULL AND status <> 'CANCELLED';

CREATE TABLE booking_participants (
    booking_id UUID NOT NULL,
    user_id UUID NOT NULL,
    added_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_booking_participants PRIMARY KEY (booking_id, user_id),
    CONSTRAINT fk_booking_participants_booking
        FOREIGN KEY (booking_id) REFERENCES bookings (id) ON DELETE CASCADE,
    CONSTRAINT fk_booking_participants_user
        FOREIGN KEY (user_id) REFERENCES api_users (id) ON DELETE CASCADE
);

CREATE INDEX ix_booking_participants_user ON booking_participants (user_id);
