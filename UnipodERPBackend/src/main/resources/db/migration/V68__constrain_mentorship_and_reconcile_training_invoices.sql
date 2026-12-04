COMMENT ON COLUMN training_sessions.facility_id IS
    'Optional explicit facility link. Legacy sessions remain unlinked because historical venue text is not a reliable facility identifier.';

ALTER TABLE mentorship_follow_ups
    ADD CONSTRAINT ck_mentorship_follow_ups_department_code
    CHECK (department_code IN ('MULTIMEDIA', 'TEXTILE', 'CNC', 'TELECOMS'));

WITH uniquely_linked_invoices AS (
    SELECT p.id AS participant_id,
           MIN(i.id::text)::uuid AS invoice_id,
           BOOL_OR(i.status IN ('PAID', 'RECEIPTED')) AS is_paid
    FROM training_participants p
    JOIN invoices i
      ON i.source_type = 'SESSION'
     AND i.source_id = p.id::text
    WHERE p.invoice_id IS NULL
      AND p.fee_ugx > 0
    GROUP BY p.id
    HAVING COUNT(*) = 1
)
UPDATE training_participants p
SET invoice_id = matched.invoice_id,
    status = CASE
        WHEN matched.is_paid AND p.status = 'PENDING_PAYMENT' THEN 'CONFIRMED'
        ELSE p.status
    END
FROM uniquely_linked_invoices matched
WHERE p.id = matched.participant_id;