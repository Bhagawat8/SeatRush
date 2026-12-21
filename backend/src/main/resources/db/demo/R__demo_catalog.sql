-- Fictional shows. Use the demo profile only on a dedicated development database.
INSERT INTO events (slug, title, category, description, image) VALUES
('afterglow','Afterglow Live','Concerts','An open-air night of electronic music. Three live acts build from sunset synths to a late-night dance set.','gig'),
('orbit','Beyond Orbit','Movies','A missing signal draws two astronauts back to a station they thought was abandoned. English with subtitles.','space'),
('derby','Pune vs Mumbai','Sports','A floodlit T20 rivalry. Gates open two hours before the first ball.','cricket'),
('night','Neon District','Movies','An overnight courier follows a trail of clues across a city that never sleeps. Hindi with subtitles.','night'),
('festival','Pulse Festival','Concerts','A night of independent music with live bands, DJs and local food stalls.','festival'),
('stage','The Last Act','Theatre','A travelling theatre company takes the stage one last time in this Marathi drama.','stage'),
('mic','Off Script','Comedy','Five comedians try new material in an intimate stand-up showcase. Hindi and English.','mic'),
('clay','Clay & Coffee','Workshops','Make a ceramic cup by hand in a small group. Materials and coffee included.','clay'),
('live','Indie Weekender','Concerts','Local artists share an outdoor stage for a night of acoustic sets and indie rock.','live')
ON CONFLICT DO NOTHING;

INSERT INTO venues (city, name) VALUES
('Pune','Mayfield Arena'), ('Pune','Orbit Cinemas'), ('Pune','Riverfront Stadium'),
('Pune','West End Theatre'), ('Pune','The Loft'), ('Mumbai','Bay Amphitheatre'),
('Mumbai','Metro Screens'), ('Mumbai','Harbour Stadium') ON CONFLICT DO NOTHING;

INSERT INTO shows (event_slug, venue_id, starts_at, admission, price_paise)
SELECT slug, v.id, ((now() AT TIME ZONE 'Asia/Kolkata')::date + days + show_time::time) AT TIME ZONE 'Asia/Kolkata', kind, rupees * 100
FROM (VALUES
    ('afterglow','Mayfield Arena',2,'19:00','GENERAL',999),
    ('orbit','Orbit Cinemas',3,'15:30','RESERVED',250),
    ('derby','Riverfront Stadium',4,'19:30','RESERVED',799),
    ('festival','Mayfield Arena',5,'18:00','GENERAL',1499),
    ('stage','West End Theatre',6,'17:00','RESERVED',399),
    ('mic','The Loft',7,'20:00','GENERAL',499),
    ('clay','The Loft',8,'11:00','GENERAL',650),
    ('night','Orbit Cinemas',8,'21:00','RESERVED',300),
    ('live','Mayfield Arena',10,'19:00','GENERAL',599),
    ('festival','Bay Amphitheatre',2,'19:00','GENERAL',1199),
    ('night','Metro Screens',3,'20:30','RESERVED',349),
    ('derby','Harbour Stadium',7,'19:00','RESERVED',899),
    ('afterglow','Bay Amphitheatre',9,'19:00','GENERAL',1399),
    ('orbit','Metro Screens',11,'14:00','RESERVED',320)
) AS sample(slug, venue, days, show_time, kind, rupees)
JOIN venues v ON v.name = sample.venue
ON CONFLICT DO NOTHING;
