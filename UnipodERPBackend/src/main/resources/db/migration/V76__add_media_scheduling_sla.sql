-- A-BE6: payment-confirmed media scheduling gains an SLA deadline and a single overdue marker.
ALTER TABLE media_requests
    ADD COLUMN IF NOT EXISTS sla_due_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS overdue_reminder_sent_at TIMESTAMPTZ;

-- Supports the overdue sweep (open statuses with an elapsed SLA and no reminder yet).
CREATE INDEX IF NOT EXISTS ix_media_requests_sla_overdue
    ON media_requests (status, sla_due_at)
    WHERE status IN ('SCHEDULED', 'IN_PRODUCTION');
