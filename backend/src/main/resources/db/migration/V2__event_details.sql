ALTER TABLE events
    ADD COLUMN genre text,
    ADD COLUMN duration_minutes smallint CHECK (duration_minutes > 0),
    ADD COLUMN audience text,
    ADD COLUMN highlights text;

ALTER TABLE venues ADD COLUMN area text;
ALTER TABLE shows
    ADD COLUMN language text,
    ADD COLUMN presentation text;

CREATE INDEX venues_by_city ON venues (city);
