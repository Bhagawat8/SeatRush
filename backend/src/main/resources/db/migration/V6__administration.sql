ALTER TABLE events ADD COLUMN visibility text NOT NULL DEFAULT 'LIVE'
    CHECK (visibility IN ('DRAFT','LIVE','ARCHIVED'));
ALTER TABLE events ADD COLUMN revision integer NOT NULL DEFAULT 0;
ALTER TABLE shows ADD COLUMN managed boolean NOT NULL DEFAULT false;

CREATE TABLE admin_changes (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor bigint NOT NULL REFERENCES accounts(id),
    slug varchar(80) NOT NULL REFERENCES events(slug),
    action text NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX checkout_paid_date ON checkouts(paid_at) WHERE paid_at IS NOT NULL;
CREATE INDEX checkout_refund_date ON checkouts(refunded_at) WHERE refunded_at IS NOT NULL;
CREATE INDEX reservations_show ON reservations(show_id);
