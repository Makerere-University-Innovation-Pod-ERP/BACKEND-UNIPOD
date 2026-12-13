-- C-BE1/C-BE2: payment gate config hook and server-side conflict detection (D-005)
CREATE EXTENSION IF NOT EXISTS btree_gist;

ALTER TABLE bookings
    ADD CONSTRAINT ex_bookings_no_overlap
    EXCLUDE USING gist (
        facility_id WITH =,
        tstzrange(starts_at, ends_at) WITH &&
    )
    WHERE (status IN (''PENDING'', ''APPROVED'', ''CHECKED_IN'', ''OUT''));
