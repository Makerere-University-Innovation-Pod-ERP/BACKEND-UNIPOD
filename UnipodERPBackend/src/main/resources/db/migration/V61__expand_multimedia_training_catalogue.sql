ALTER TABLE training_sessions
    ADD COLUMN training_track VARCHAR(32) NOT NULL DEFAULT 'OTHER',
    ADD COLUMN modules VARCHAR(2000) NOT NULL DEFAULT '',
    ADD COLUMN certificate_title VARCHAR(200),
    ADD COLUMN student_fee_ugx INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN public_fee_ugx INTEGER NOT NULL DEFAULT 0;

UPDATE training_sessions
SET student_fee_ugx = fee,
    public_fee_ugx = fee;

ALTER TABLE training_sessions
    ADD CONSTRAINT ck_training_sessions_track CHECK (training_track IN (
        'PHOTOGRAPHY',
        'VIDEOGRAPHY',
        'CAMERA_OPERATIONS',
        'PODCAST_PRODUCTION',
        'CONTENT_CREATION',
        'MARKETING_BRANDING',
        'MUSIC_PRODUCTION',
        'SOUND_MIXING',
        'BUSINESS_MENTORSHIP',
        'OTHER'
    )),
    ADD CONSTRAINT ck_training_sessions_student_fee CHECK (student_fee_ugx >= 0),
    ADD CONSTRAINT ck_training_sessions_public_fee CHECK (public_fee_ugx >= 0);

ALTER TABLE training_participants
    ADD COLUMN participant_type VARCHAR(24) NOT NULL DEFAULT 'PUBLIC',
    ADD COLUMN fee_ugx INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN invoice_id UUID;

UPDATE training_participants p
SET fee_ugx = s.fee
FROM training_sessions s
WHERE p.session_id = s.id;

ALTER TABLE training_participants
    ADD CONSTRAINT ck_training_participants_type CHECK (participant_type IN (
        'STUDENT',
        'PUBLIC',
        'ORGANISATION'
    )),
    ADD CONSTRAINT ck_training_participants_fee CHECK (fee_ugx >= 0),
    ADD CONSTRAINT fk_training_participants_invoice
        FOREIGN KEY (invoice_id) REFERENCES invoices (id);

CREATE INDEX ix_training_participants_invoice ON training_participants (invoice_id)
    WHERE invoice_id IS NOT NULL;
