ALTER TABLE reservations ADD COLUMN cancelled_at timestamptz;
ALTER TABLE reservations ADD CHECK (cancelled_at IS NULL OR confirmed_at IS NOT NULL);

CREATE TABLE checkouts (
    reservation_id uuid PRIMARY KEY REFERENCES reservations(id),
    mode text NOT NULL CHECK (mode IN ('LOCAL', 'RAZORPAY_TEST')),
    state text NOT NULL CHECK (state IN ('CREATING','OPEN','FAILED','VERIFYING','PAID',
        'REFUND_PENDING','REFUND_FAILED','REFUNDED')),
    amount bigint NOT NULL CHECK (amount > 0),
    discount bigint NOT NULL DEFAULT 0 CHECK (discount >= 0),
    receipt uuid UNIQUE NOT NULL DEFAULT gen_random_uuid(),
    order_id text UNIQUE,
    payment_id text UNIQUE,
    refund_key uuid NOT NULL DEFAULT gen_random_uuid(),
    refund_id text UNIQUE,
    reason text CHECK (reason IN ('CANCELLED','LATE_CAPTURE')),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    paid_at timestamptz,
    refunded_at timestamptz,
    next_check timestamptz NOT NULL DEFAULT clock_timestamp(),
    CHECK (state = 'CREATING' OR order_id IS NOT NULL),
    CHECK ((state IN ('PAID','REFUND_PENDING','REFUND_FAILED','REFUNDED')) = (payment_id IS NOT NULL)),
    CHECK (state <> 'REFUNDED' OR (refund_id IS NOT NULL AND refunded_at IS NOT NULL))
);

CREATE INDEX checkout_recovery ON checkouts(next_check)
    WHERE state IN ('OPEN','FAILED','VERIFYING','REFUND_PENDING');
