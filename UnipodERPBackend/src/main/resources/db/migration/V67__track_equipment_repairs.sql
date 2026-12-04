ALTER TABLE fault_reports
    ADD COLUMN repair_status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    ADD COLUMN assigned_to VARCHAR(254),
    ADD COLUMN repair_due_at TIMESTAMPTZ,
    ADD COLUMN repair_cost_ugx BIGINT,
    ADD COLUMN resolved_at TIMESTAMPTZ,
    ADD COLUMN resolution_note VARCHAR(2000),
    ADD CONSTRAINT ck_fault_reports_repair_status
        CHECK (repair_status IN ('OPEN', 'IN_REPAIR', 'RESOLVED')),
    ADD CONSTRAINT ck_fault_reports_repair_cost
        CHECK (repair_cost_ugx IS NULL OR repair_cost_ugx >= 0),
    ADD CONSTRAINT ck_fault_reports_resolution
        CHECK ((repair_status = 'RESOLVED') = (resolved_at IS NOT NULL)),
    ADD CONSTRAINT ck_fault_reports_assigned_for_repair
        CHECK (repair_status <> 'IN_REPAIR' OR (assigned_to IS NOT NULL AND btrim(assigned_to) <> '')),
    ADD CONSTRAINT ck_fault_reports_resolution_note
        CHECK (repair_status <> 'RESOLVED' OR (resolution_note IS NOT NULL AND btrim(resolution_note) <> ''));

UPDATE fault_reports fr
SET repair_status = 'RESOLVED',
    resolved_at = COALESCE(fr.reported_at, now()),
    resolution_note = 'Backfilled: equipment was already marked working before repair tracking.'
FROM equipment_items e
WHERE fr.equipment_id = e.id
  AND fr.repair_status = 'OPEN'
  AND e.state <> 'FAULTY';

CREATE INDEX ix_fault_reports_repair_queue
    ON fault_reports (repair_status, repair_due_at, reported_at DESC)
    WHERE equipment_id IS NOT NULL AND repair_status <> 'RESOLVED';