-- One immutable unit per physical seat or general-admission place.
CREATE TABLE inventory (
    show_id bigint NOT NULL REFERENCES shows(id) ON DELETE CASCADE,
    unit integer NOT NULL CHECK (unit > 0),
    label text NOT NULL,
    tier text NOT NULL,
    price_paise integer NOT NULL CHECK (price_paise >= 0),
    PRIMARY KEY (show_id, unit),
    UNIQUE (show_id, label)
);

CREATE TABLE reservations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    show_id bigint NOT NULL REFERENCES shows(id),
    account_id bigint NOT NULL REFERENCES accounts(id),
    request_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    expires_at timestamptz NOT NULL,
    confirmed_at timestamptz,
    released_at timestamptz,
    UNIQUE (account_id, request_id),
    UNIQUE (show_id, id),
    CHECK (confirmed_at IS NULL OR (released_at IS NULL AND confirmed_at < expires_at))
);
CREATE INDEX reservations_by_owner ON reservations (account_id, show_id, created_at DESC);

CREATE TABLE reservation_items (
    show_id bigint NOT NULL,
    unit integer NOT NULL,
    reservation_id uuid NOT NULL,
    price_paise integer NOT NULL CHECK (price_paise >= 0),
    active boolean NOT NULL DEFAULT true,
    PRIMARY KEY (reservation_id, unit),
    FOREIGN KEY (show_id, unit) REFERENCES inventory(show_id, unit),
    FOREIGN KEY (show_id, reservation_id) REFERENCES reservations(show_id, id)
);

-- Expired claims are retired under the inventory lock before a unit is reused.
CREATE UNIQUE INDEX single_active_claim ON reservation_items(show_id, unit) WHERE active;
