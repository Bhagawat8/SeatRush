-- Keep this isolated demo calendar usable after a break between development sessions.
-- Move shows in the direction of travel to avoid collisions within the same venue.
DO $$
DECLARE
    shift_days integer;
    slot record;
BEGIN
    SELECT (now() AT TIME ZONE 'Asia/Kolkata')::date + 1
        - (min(starts_at) AT TIME ZONE 'Asia/Kolkata')::date
    INTO shift_days FROM shows;

    -- Never move a show after a customer has made a hold. Repeat the demo
    -- programme in a new window once the previous programme has ended.
    IF EXISTS (SELECT 1 FROM reservations) THEN
        IF NOT EXISTS (SELECT 1 FROM shows WHERE starts_at > now()) THEN
            INSERT INTO shows (event_slug, venue_id, starts_at, admission, price_paise, language, presentation)
            SELECT event_slug, venue_id, starts_at + shift_days * interval '24 hours',
                   admission, price_paise, language, presentation
            FROM shows WHERE starts_at < (SELECT min(starts_at) FROM shows) + interval '10 days'
            ON CONFLICT DO NOTHING;
        END IF;
        RETURN;
    END IF;

    IF shift_days <> 0 THEN
        FOR slot IN SELECT id FROM shows ORDER BY CASE WHEN shift_days > 0 THEN starts_at END DESC, starts_at ASC LOOP
            UPDATE shows SET starts_at = starts_at + shift_days * interval '24 hours'
            WHERE id = slot.id;
        END LOOP;
    END IF;
END $$;
