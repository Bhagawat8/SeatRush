CREATE TABLE tickets (
    reservation_id uuid NOT NULL REFERENCES checkouts(reservation_id) ON DELETE CASCADE,
    unit integer NOT NULL,
    code text UNIQUE NOT NULL DEFAULT ('SR1:' || replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '')),
    admitted_at timestamptz,
    admitted_by bigint REFERENCES accounts(id),
    PRIMARY KEY (reservation_id, unit),
    FOREIGN KEY (reservation_id, unit) REFERENCES reservation_items(reservation_id, unit),
    CHECK ((admitted_at IS NULL) = (admitted_by IS NULL))
);

-- Existing paid orders get passes without sending retrospective email.
INSERT INTO tickets(reservation_id, unit)
SELECT c.reservation_id, ri.unit FROM checkouts c
JOIN reservation_items ri USING (reservation_id)
WHERE c.state='PAID' AND ri.active;

CREATE TABLE confirmation_mail (
    reservation_id uuid PRIMARY KEY REFERENCES checkouts(reservation_id) ON DELETE CASCADE,
    recipient text NOT NULL,
    subject text NOT NULL,
    body text NOT NULL,
    state text NOT NULL CHECK (state IN ('PREVIEW','PENDING','SENT','FAILED','SKIPPED')),
    attempts integer NOT NULL DEFAULT 0,
    next_try timestamptz NOT NULL DEFAULT now(),
    sent_at timestamptz
);
CREATE INDEX mail_due ON confirmation_mail(next_try) WHERE state='PENDING';
