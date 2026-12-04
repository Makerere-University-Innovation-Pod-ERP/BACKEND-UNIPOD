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
        CHECK ((repair_status = 'RESOLVED') = (resolved_at IS NOT NULL));

CREATE INDEX ix_fault_reports_repair_queue
    ON fault_reports (repair_status, repair_due_at, reported_at DESC)
    WHERE equipment_id IS NOT NULL AND repair_status <> 'RESOLVED';
