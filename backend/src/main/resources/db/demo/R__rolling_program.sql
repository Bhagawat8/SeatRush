-- Separate programme templates from staff-managed shows. Keep all existing show IDs and claims.
CREATE TABLE IF NOT EXISTS programme (
 venue_id bigint REFERENCES venues(id), event_slug varchar(80) REFERENCES events(slug),
 local_time time, admission text, price_paise integer, language text, presentation text,
 cadence integer, phase integer, PRIMARY KEY(venue_id,event_slug,local_time)
);
INSERT INTO programme
 SELECT DISTINCT ON (venue_id,event_slug,(starts_at AT TIME ZONE 'Asia/Kolkata')::time)
 venue_id,event_slug,(starts_at AT TIME ZONE 'Asia/Kolkata')::time,admission,price_paise,language,presentation,
 CASE WHEN event_slug IN ('orbit','night') THEN 1 ELSE 7 END,
 CASE event_slug WHEN 'afterglow' THEN 1 WHEN 'festival' THEN 3 WHEN 'stage' THEN 2 WHEN 'mic' THEN 4 ELSE 6 END
 FROM shows WHERE NOT managed ORDER BY 1,2,3,starts_at
 ON CONFLICT DO NOTHING;

INSERT INTO events(slug,title,category,description,image,genre,duration_minutes,audience,highlights) VALUES
 ('strings','Strings at Sunset','Concerts','An evening of sitar and tabla under the stars.','live','Indian classical',105,'All ages','A student ensemble opens for a sitar and tabla duet.'),
 ('improv','Make It Up','Comedy','Your suggestions turn into a new scene every five minutes.','mic','Improv',75,'16+','Bring a prompt for the final audience round.'),
 ('monsoon','Monsoon Letters','Theatre','Two sisters retrace a family journey through handwritten letters.','stage','Drama',125,'12+','Live narration and original music.'),
 ('prints','Block Print Lab','Workshops','Carve a botanical motif and print a cotton tote.','clay','Textiles',135,'12+','All tools, inks and a cotton tote included.'),
 ('steps','Rhythm of Kathak','Theatre','A dance journey through three generations of Kathak artists.','stage','Classical dance',100,'All ages','A live ensemble accompanies eight dancers.'),
 ('relay','City Sprint League','Sports','Watch club runners compete over four relay distances.','cricket','Athletics',160,'All ages','Includes junior finals and a mixed relay.'),
 ('synth','Midnight Synth Club','Concerts','Two independent producers share the stage for a live synth set.','festival','Electronic',120,'18+','A live light show follows the beat.'),
 ('metro','The Last Metro','Movies','A photographer boards an empty train and discovers a city below the city.','night','Thriller',118,'13+','Includes English subtitles.'),
 ('tide','Beyond the Tide','Movies','A sailing crew attempts a crossing ahead of the monsoon.','space','Adventure',102,'All ages','Filmed on the Konkan coast.'),
 ('beans','Coffee Tasting Table','Workshops','Learn how grind size and temperature change the flavour of coffee.','clay','Coffee',90,'16+','Taste three single-origin brews.'),
 ('duets','Duets in the Park','Concerts','Four singer-songwriters perform unplugged arrangements.','gig','Acoustic',150,'All ages','Includes a collaborative encore.'),
 ('poems','Verse After Dark','Theatre','Spoken word with a live bass score.','mic','Poetry',85,'16+','Six poets perform new work.'),
 ('blitz','Grandmaster Blitz','Sports','Watch a live chess showdown against the clock.','stage','Chess',150,'All ages','Live commentary between rounds.'),
 ('sketch','Urban Sketch Walk','Workshops','Draw the old city with a local illustrator.','live','Drawing',120,'12+','Includes sketchbook and pencils.'),
 ('fables','The Forest Lantern','Theatre','A shadow puppet adventure for the whole family.','stage','Puppetry',70,'All ages','Meet the puppeteers after the show.'),
 ('rooftop','Rooftop Punchlines','Comedy','An open-air stand-up showcase featuring five comics.','mic','Stand-up',90,'18+','New material from touring artists.')
 ON CONFLICT DO NOTHING;

DO $$
DECLARE
 city_name text;
 lineup text[];
 item text;
 hall text;
 v bigint;
 idx integer;
BEGIN
 FOREACH city_name IN ARRAY ARRAY['Pune','Mumbai','Bengaluru','Delhi'] LOOP
  lineup := CASE WHEN city_name IN ('Pune','Mumbai')
   THEN ARRAY['strings','improv','monsoon','prints','steps','relay','synth']
   ELSE ARRAY['strings','improv','monsoon','prints','steps','relay','synth','metro','tide','beans','duets','poems','blitz','sketch','fables','rooftop'] END;
  idx := 0;
  FOREACH item IN ARRAY lineup LOOP
    idx := idx + 1;
    hall := (ARRAY['Garden Bowl','Basement Club','North Playhouse','Maker Studio','Culture Hall','Athletics Ground','Sky Arena','Cine Central','Blue Screen','Brew School','Fern Park','Verse House','Chess Club','Art Square','Puppet Hall','Sky Deck'])[idx];
    INSERT INTO venues(city,name,area) VALUES(city_name,hall,'Central district') ON CONFLICT DO NOTHING;
    SELECT id INTO v FROM venues WHERE city=city_name AND name=hall;
    INSERT INTO programme
     SELECT v,item, CASE WHEN category='Workshops' THEN time '11:30' ELSE time '18:00' + (idx%4)*interval '30 minutes' END,
     CASE WHEN category IN ('Sports','Theatre','Movies') THEN 'RESERVED' ELSE 'GENERAL' END,
     (250+idx*35)*100,CASE WHEN category='Sports' THEN 'Live match' ELSE 'English' END,
     CASE category WHEN 'Movies' THEN '2D' WHEN 'Sports' THEN 'Stadium' WHEN 'Theatre' THEN 'Live theatre' WHEN 'Workshops' THEN 'Studio' ELSE 'Open air' END,
     7,idx%7 FROM events WHERE slug=item ON CONFLICT DO NOTHING;
  END LOOP;
 END LOOP;
END $$;

CREATE OR REPLACE FUNCTION fill_calendar() RETURNS integer LANGUAGE plpgsql AS $$
DECLARE slot record; added integer:=0; origin date:=(now() AT TIME ZONE 'Asia/Kolkata')::date;
BEGIN
 IF NOT pg_try_advisory_xact_lock(7103019) THEN RETURN 0; END IF;
 INSERT INTO shows(event_slug,venue_id,starts_at,admission,price_paise,language,presentation)
 SELECT p.event_slug,p.venue_id,t.ts,p.admission,p.price_paise,p.language,p.presentation
 FROM programme p JOIN events e ON e.slug=p.event_slug AND e.visibility='LIVE'
 CROSS JOIN generate_series(1,14) AS d
 CROSS JOIN LATERAL (SELECT ((origin+d)+p.local_time) AT TIME ZONE 'Asia/Kolkata' AS ts) t
 WHERE (origin+d-date '2025-01-01')%p.cadence=p.phase
 AND NOT EXISTS (SELECT FROM shows s JOIN events other ON other.slug=s.event_slug
   WHERE s.venue_id=p.venue_id AND s.starts_at<t.ts+(e.duration_minutes+20)*interval '1 minute'
   AND s.starts_at+(other.duration_minutes+20)*interval '1 minute'>t.ts)
 ORDER BY t.ts,p.venue_id ON CONFLICT DO NOTHING;
 GET DIAGNOSTICS added = ROW_COUNT;
 FOR slot IN SELECT s.id,s.event_slug,s.admission,e.category
    FROM shows s JOIN events e ON e.slug=s.event_slug WHERE NOT managed AND s.starts_at>now()
    AND NOT EXISTS(SELECT FROM inventory i WHERE i.show_id=s.id)
 LOOP
   PERFORM build_inventory(slot.id,
    CASE WHEN slot.event_slug='derby' THEN 720 WHEN slot.category='Sports' THEN 360
      WHEN slot.category='Theatre' THEN 144 WHEN slot.admission='RESERVED' THEN 80
      WHEN slot.category='Workshops' THEN 24 ELSE 120 END,
    CASE WHEN slot.category='Sports' THEN 18 WHEN slot.category='Theatre' THEN 12 ELSE 10 END,
    CASE WHEN slot.category='Sports' THEN 9 WHEN slot.category='Theatre' THEN 6 ELSE 3 END,
    CASE WHEN slot.event_slug='synth' THEN 99 WHEN slot.event_slug IN ('orbit','night') AND slot.id<14 THEN 0 WHEN slot.event_slug IN ('orbit','night') AND slot.id%3<>0 THEN 0 ELSE 36+(slot.id%45)::int END);
 END LOOP;
 RETURN added;
END $$;
-- Upgrade only untouched future sample layouts. A single history record freezes the entire layout.
DELETE FROM inventory i USING shows s,events e WHERE i.show_id=s.id AND s.event_slug=e.slug
 AND NOT s.managed AND e.category IN ('Sports','Theatre') AND s.starts_at>now()
 AND NOT EXISTS(SELECT FROM reservations WHERE show_id=s.id);
