-- Anchor to the original seed, even when upgrading a long-lived local demo.
UPDATE events e
SET genre = info.genre, duration_minutes = info.minutes, audience = info.audience, highlights = info.highlights
FROM (VALUES
    ('orbit','Sci-fi thriller',134,'U/A 13+','Follow flight engineer Tara Sen and her brother as they trace a distress call to their own abandoned research station. The countdown unfolds in real time during the final act.'),
    ('night','Mystery',116,'U/A 16+','One delivery, four addresses and a final train out of the city. Director Meera Rao turns a single rainy night into a chase through the backstreets of Mumbai.'),
    ('afterglow','Electronic',210,'18+','Rhea Vale opens at sunset, followed by a live percussion set from Mono North and a closing set by Ambient Club. Gates open one hour before the music.'),
    ('derby','T20 cricket',240,'All ages','Watch the two sides meet under the lights. Come early for the warm-up and the toss. Choose a numbered seat in the stands at the next stage of booking.'),
    ('festival','Indie & dance',270,'16+','Catch Juniper Lane, Static Hour and Echo Street on the main stage. Food vendors and a second acoustic stage open at the same time as the gates.'),
    ('stage','Drama',110,'12+','A cast of six plays three generations of performers as they prepare to leave their home theatre. The performance includes a ten-minute interval.'),
    ('mic','Stand-up',90,'18+','A rotating lineup performs short sets followed by a crowd-work finale. Doors open 30 minutes before the show. Seating is first come, first served.'),
    ('clay','Pottery',120,'12+','Learn pinch and coil techniques with a studio potter. Pick a glaze for your cup and collect it from the studio after firing the following week.'),
    ('live','Indie rock',180,'All ages','Bring a picnic blanket for a relaxed lawn show. The lineup starts with acoustic duos before the full band takes the stage at dusk.')
) AS info(slug, genre, minutes, audience, highlights)
WHERE info.slug = e.slug;

INSERT INTO venues (city, name) VALUES
    ('Pune','Vista Cinemas'), ('Pune','Grand Pavilion'), ('Mumbai','Skyline Cinema'),
    ('Mumbai','Studio Nine'), ('Mumbai','Royal Theatre')
ON CONFLICT DO NOTHING;

UPDATE venues v SET area = info.area
FROM (VALUES
    ('Orbit Cinemas','Koregaon Park'), ('Grand Pavilion','Baner'), ('Vista Cinemas','Kothrud'),
    ('West End Theatre','Shivajinagar'), ('Mayfield Arena','Kharadi'), ('Riverfront Stadium','Balewadi'),
    ('The Loft','Viman Nagar'), ('Metro Screens','Andheri West'), ('Skyline Cinema','Lower Parel'),
    ('Bay Amphitheatre','Bandra West'), ('Harbour Stadium','Worli'), ('Studio Nine','Powai'),
    ('Royal Theatre','Dadar')
) AS info(name, area) WHERE info.name = v.name;

-- Each cinema has one screen. Stagger morning, matinee and evening programmes.
WITH calendar AS (
    SELECT (min(starts_at) AT TIME ZONE 'Asia/Kolkata')::date AS first_day FROM shows
), slots(venue, slug, at_time, rupees, lang, screen) AS (VALUES
    ('Orbit Cinemas','orbit','10:00',180,'English','2D'),
    ('Orbit Cinemas','orbit','15:30',250,'English','3D'),
    ('Orbit Cinemas','night','18:30',280,'Hindi','2D'),
    ('Orbit Cinemas','night','21:00',300,'Hindi','2D'),
    ('Vista Cinemas','night','11:00',160,'Hindi','2D'),
    ('Vista Cinemas','orbit','14:15',220,'Hindi','2D'),
    ('Vista Cinemas','orbit','19:00',360,'English','3D'),
    ('Grand Pavilion','orbit','12:30',420,'English','IMAX 3D'),
    ('Grand Pavilion','orbit','18:00',550,'English','IMAX 3D'),
    ('Grand Pavilion','night','21:30',320,'Hindi','2D'),
    ('Metro Screens','orbit','14:00',320,'English','3D'),
    ('Metro Screens','night','20:30',349,'Hindi','2D'),
    ('Skyline Cinema','night','10:45',200,'Hindi','2D'),
    ('Skyline Cinema','orbit','13:15',240,'Hindi','2D'),
    ('Skyline Cinema','orbit','19:30',480,'English','IMAX 3D')
)
INSERT INTO shows (event_slug, venue_id, starts_at, admission, price_paise, language, presentation)
SELECT slots.slug, v.id, (first_day + d + at_time::time) AT TIME ZONE 'Asia/Kolkata',
       'RESERVED', rupees * 100, lang, screen
FROM calendar CROSS JOIN generate_series(0, 6) AS day_number(d)
CROSS JOIN slots JOIN venues v ON v.name = slots.venue
ON CONFLICT (venue_id, starts_at) DO UPDATE
SET language = excluded.language, presentation = excluded.presentation
WHERE shows.event_slug = excluded.event_slug;

WITH calendar AS (
    SELECT (min(starts_at) AT TIME ZONE 'Asia/Kolkata')::date AS first_day FROM shows
)
INSERT INTO shows (event_slug, venue_id, starts_at, admission, price_paise)
SELECT slug, v.id, (first_day + days + at_time::time) AT TIME ZONE 'Asia/Kolkata', kind, rupees * 100
FROM calendar CROSS JOIN (VALUES
    ('stage','Royal Theatre',3,'18:00','RESERVED',450),
    ('clay','Studio Nine',4,'11:00','GENERAL',750),
    ('mic','Studio Nine',5,'20:00','GENERAL',599),
    ('live','Bay Amphitheatre',8,'17:00','GENERAL',799),
    ('stage','West End Theatre',5,'20:00','RESERVED',499),
    ('clay','The Loft',6,'15:30','GENERAL',650),
    ('mic','The Loft',7,'19:00','GENERAL',399)
) AS extra(slug, venue, days, at_time, kind, rupees)
JOIN venues v ON v.name = extra.venue
ON CONFLICT DO NOTHING;

UPDATE shows SET language = CASE event_slug
    WHEN 'orbit' THEN 'English' WHEN 'night' THEN 'Hindi' WHEN 'stage' THEN 'Marathi'
    WHEN 'derby' THEN 'Live match' ELSE 'Hindi & English' END,
    presentation = CASE event_slug WHEN 'orbit' THEN '3D' WHEN 'night' THEN '2D'
        WHEN 'clay' THEN 'Studio' WHEN 'stage' THEN 'Live theatre' WHEN 'mic' THEN 'Live comedy'
        WHEN 'derby' THEN 'Stadium' ELSE 'Open air' END
WHERE language IS NULL;
