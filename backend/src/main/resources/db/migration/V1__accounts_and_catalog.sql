CREATE TABLE accounts (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email varchar(254) NOT NULL UNIQUE CHECK (email = lower(trim(email))),
    password_hash text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE events (
    slug varchar(80) PRIMARY KEY,
    title text NOT NULL,
    category text NOT NULL CHECK (category IN ('Movies','Concerts','Sports','Theatre','Comedy','Workshops')),
    description text NOT NULL,
    image text NOT NULL
);

CREATE TABLE venues (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name text NOT NULL,
    city text NOT NULL,
    UNIQUE (city, name)
);

CREATE TABLE shows (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_slug varchar(80) NOT NULL REFERENCES events(slug),
    venue_id bigint NOT NULL REFERENCES venues(id),
    starts_at timestamptz NOT NULL,
    admission text NOT NULL CHECK (admission IN ('RESERVED','GENERAL')),
    price_paise integer NOT NULL CHECK (price_paise >= 0),
    UNIQUE (venue_id, starts_at)
);
CREATE INDEX shows_by_time ON shows (starts_at);
CREATE INDEX shows_by_event ON shows (event_slug, starts_at);

CREATE TABLE saved_events (
    account_id bigint NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    event_slug varchar(80) NOT NULL REFERENCES events(slug) ON DELETE CASCADE,
    PRIMARY KEY (account_id, event_slug)
);
