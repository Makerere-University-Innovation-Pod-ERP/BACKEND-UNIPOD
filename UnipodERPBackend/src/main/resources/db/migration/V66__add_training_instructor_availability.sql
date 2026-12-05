CREATE TABLE training_instructor_availability (
    id UUID PRIMARY KEY,
    department_id UUID NOT NULL REFERENCES sectors (id) ON DELETE RESTRICT,
    facilitator VARCHAR(200) NOT NULL,
    day_of_week VARCHAR(9) NOT NULL,
    starts_at TIME NOT NULL,
    ends_at TIME NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by VARCHAR(254) NOT NULL,
    CONSTRAINT ck_training_instructor_availability_facilitator CHECK (btrim(facilitator) <> ''),
    CONSTRAINT ck_training_instructor_availability_day
        CHECK (day_of_week IN ('MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY')),
    CONSTRAINT ck_training_instructor_availability_time CHECK (ends_at > starts_at),
    CONSTRAINT ck_training_instructor_availability_dates
        CHECK (effective_to IS NULL OR effective_to >= effective_from)
);

CREATE INDEX ix_training_instructor_availability_lookup
    ON training_instructor_availability (department_id, lower(facilitator), day_of_week)
    WHERE active = TRUE;

CREATE INDEX ix_training_instructor_availability_department
    ON training_instructor_availability (department_id, facilitator, day_of_week, starts_at);