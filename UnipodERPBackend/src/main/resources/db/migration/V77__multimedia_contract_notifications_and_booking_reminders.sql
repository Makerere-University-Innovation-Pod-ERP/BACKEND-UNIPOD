-- B-BE5: contracts keep a client contact and remember which milestone reminders were sent.
-- C-BE4: bookings remember that their "starting soon" reminder was sent.
ALTER TABLE media_contracts
    ADD COLUMN IF NOT EXISTS client_email VARCHAR(254),
    ADD COLUMN IF NOT EXISTS milestone_reminders_sent JSONB NOT NULL DEFAULT '[]'::jsonb;

ALTER TABLE bookings
    ADD COLUMN IF NOT EXISTS reminder_sent_at TIMESTAMPTZ;

-- Supports the reminder sweep: approved bookings that start soon and have not been reminded.
CREATE INDEX IF NOT EXISTS ix_bookings_reminder_due
    ON bookings (starts_at)
    WHERE status = 'APPROVED' AND reminder_sent_at IS NULL;
