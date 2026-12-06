-- The fact-finding step is gone: reception forwards a brief straight to a
-- department, and it waits there until a coordinator assigns reviewers.

-- 1. Former fact-finding officers keep the same case access as reception
--    (view and edit every case), so they become receptionists.
UPDATE api_users
SET role = 'RECEPTIONIST'
WHERE role = 'FACT_FINDING_OFFICER';

ALTER TABLE api_users DROP CONSTRAINT ck_api_users_role;
ALTER TABLE api_users ADD CONSTRAINT ck_api_users_role CHECK (role IN (
    'ADMINISTRATOR',
    'INNOVATION_COORDINATOR',
    'DEPARTMENT_COORDINATOR',
    'RECEPTIONIST',
    'REVIEWER',
    'SECTOR_OFFICER',
    'IP_LIAISON',
    'SUBMITTER',
    'FINANCE_OFFICER',
    'OBSERVER',
    'TELECOMS_DOMAIN_OWNER',
    'TEXTILE_DOMAIN_OWNER',
    'MULTIMEDIA_OFFICER'
));

-- Grants cascade from the config row.
DELETE FROM role_permission_configs WHERE role = 'FACT_FINDING_OFFICER';

-- 2. Briefs that were mid fact-finding go back to "forwarded", where a
--    coordinator can now assign reviewers directly. Their history rows keep
--    the IN_FACT_FINDING stage as a record of what happened.
UPDATE submissions
SET stage = 'FORWARDED',
    updated_at = CURRENT_TIMESTAMP
WHERE stage = 'IN_FACT_FINDING';

-- 3. Make the operational departments available as forwarding destinations.
--    Notification addresses are placeholders: set the real ones in
--    Admin > Departments.
INSERT INTO sectors (id, name, notification_email, active, created_at, updated_at, version)
SELECT dept.id, dept.name, dept.email, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0
FROM (
    VALUES
        ('20000000-0000-0000-0000-000000000001'::uuid, 'CNC', 'cnc@example.invalid'),
        ('20000000-0000-0000-0000-000000000002'::uuid, 'Textile', 'textile@example.invalid'),
        ('20000000-0000-0000-0000-000000000003'::uuid, 'Multimedia', 'multimedia@example.invalid'),
        ('20000000-0000-0000-0000-000000000004'::uuid, 'Telecoms', 'telecoms@example.invalid')
) AS dept(id, name, email)
WHERE NOT EXISTS (
    SELECT 1 FROM sectors s WHERE lower(s.name) = lower(dept.name)
);
