-- Keep this isolated demo calendar usable after a break between development sessions.
-- Move later shows first to avoid collisions within the same venue.
DO $$
DECLARE
    shift_days integer;
    slot record;
BEGIN
    SELECT (now() AT TIME ZONE 'Asia/Kolkata')::date + 2
        - (min(starts_at) AT TIME ZONE 'Asia/Kolkata')::date
    INTO shift_days FROM shows;

    IF shift_days > 0 THEN
        FOR slot IN SELECT id FROM shows ORDER BY starts_at DESC LOOP
            UPDATE shows SET starts_at = starts_at + shift_days * interval '24 hours'
            WHERE id = slot.id;
        END LOOP;
    END IF;
END $$;
