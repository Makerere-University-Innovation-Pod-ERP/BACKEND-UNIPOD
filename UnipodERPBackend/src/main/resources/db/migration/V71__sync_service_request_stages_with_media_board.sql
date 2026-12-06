-- Service requests worked on the media board before the board updated their stage
-- stayed FORWARDED. Bring them in line with their media requests.
WITH board AS (
    SELECT brief_id,
           CASE
               WHEN bool_and(status IN ('DELIVERED', 'COMPLETED', 'CANCELLED'))
                    AND bool_or(status IN ('DELIVERED', 'COMPLETED')) THEN 'COMPLETED'
               WHEN bool_or(status IN ('SCHEDULED', 'IN_PRODUCTION', 'DELIVERED', 'COMPLETED')) THEN 'IN_PROGRESS'
           END AS target
    FROM media_requests
    WHERE brief_id IS NOT NULL
    GROUP BY brief_id
), moved AS (
    SELECT s.id, s.stage AS from_stage, board.target
    FROM submissions s
    JOIN board ON board.brief_id = s.id
    WHERE s.category = 'SERVICE_REQUEST'
      AND s.stage IN ('FORWARDED', 'IN_PROGRESS')
      AND s.stage <> board.target
), updated AS (
    UPDATE submissions s
    SET stage = moved.target, updated_at = now(), version = s.version + 1
    FROM moved
    WHERE s.id = moved.id
)
INSERT INTO case_stage_history (id, submission_id, from_stage, to_stage, changed_by, note, changed_at)
SELECT gen_random_uuid(), id, from_stage, target, 'system', 'Synced with the media board', now()
FROM moved;
