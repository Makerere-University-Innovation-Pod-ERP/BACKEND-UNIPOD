ALTER TABLE training_sessions
    ADD COLUMN facility_id UUID REFERENCES facilities (id);

UPDATE training_sessions session
SET facility_id = facility.id
FROM facilities facility
WHERE session.facility_id IS NULL
  AND lower(btrim(session.venue)) = lower(btrim(facility.name));

CREATE INDEX ix_training_sessions_facility_time
    ON training_sessions (facility_id, starts_at, ends_at)
    WHERE facility_id IS NOT NULL;
