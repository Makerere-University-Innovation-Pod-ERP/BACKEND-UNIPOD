ALTER TABLE training_sessions
    ADD COLUMN facility_id UUID REFERENCES facilities (id);

CREATE INDEX ix_training_sessions_facility_time
    ON training_sessions (facility_id, starts_at, ends_at)
    WHERE facility_id IS NOT NULL;
