ALTER TABLE media_requests
    ADD COLUMN IF NOT EXISTS reminder_sent_at TIMESTAMPTZ;
