ALTER TABLE mentorship_follow_ups
    ADD COLUMN department_code VARCHAR(32) NOT NULL DEFAULT 'MULTIMEDIA',
    ADD COLUMN program_name VARCHAR(200) NOT NULL DEFAULT '',
    ADD COLUMN cohort VARCHAR(200) NOT NULL DEFAULT '',
    ADD COLUMN outcome VARCHAR(1000) NOT NULL DEFAULT '',
    ADD COLUMN next_steps VARCHAR(1000) NOT NULL DEFAULT '',
    ADD COLUMN progress_percent INTEGER NOT NULL DEFAULT 0;

ALTER TABLE mentorship_follow_ups
    ADD CONSTRAINT ck_mentorship_follow_ups_progress CHECK (progress_percent BETWEEN 0 AND 100);

ALTER TABLE mentorship_follow_ups
    ADD CONSTRAINT ck_mentorship_follow_ups_department_code
    CHECK (department_code IN ('MULTIMEDIA', 'TEXTILE', 'CNC', 'TELECOMS'));

CREATE INDEX ix_mentorship_follow_ups_department_schedule
    ON mentorship_follow_ups (department_code, scheduled_date, id);
