-- Module 3: reservation deposits and cancellation / no-show fees. Reuses the payments table (and so Paystack,
-- webhooks, reconciliation and refunds): a deposit is a payment that belongs to a reservation instead of an order.

-- Policy. branch_id NULL is the default for every branch; a branch row overrides it.
CREATE TABLE reservation_payment_settings (
    id UUID PRIMARY KEY,
    branch_id UUID REFERENCES branches(id) ON DELETE CASCADE,
    payment_mode VARCHAR(10) NOT NULL DEFAULT 'NONE' CHECK (payment_mode IN ('NONE', 'OPTIONAL', 'REQUIRED')),
    deposit_type VARCHAR(10) NOT NULL DEFAULT 'FIXED' CHECK (deposit_type IN ('FIXED', 'PER_GUEST')),
    deposit_amount NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (deposit_amount >= 0),
    -- Deposits only for parties of at least this size (1 = every booking).
    min_party_size INT NOT NULL DEFAULT 1 CHECK (min_party_size >= 1),
    -- Minutes an unpaid REQUIRED-deposit booking holds the table before it is released.
    payment_hold_mins INT NOT NULL DEFAULT 15 CHECK (payment_hold_mins BETWEEN 5 AND 1440),
    deposit_deductible BOOLEAN NOT NULL DEFAULT TRUE,
    -- Cancelling at least this many minutes before the booking is free.
    free_cancel_window_mins INT NOT NULL DEFAULT 1440 CHECK (free_cancel_window_mins >= 0),
    refund_within_window BOOLEAN NOT NULL DEFAULT TRUE,
    late_cancel_fee_type VARCHAR(20) NOT NULL DEFAULT 'NONE' CHECK (late_cancel_fee_type IN ('NONE', 'FIXED', 'PERCENT_OF_DEPOSIT')),
    late_cancel_fee_value NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (late_cancel_fee_value >= 0),
    no_show_fee_type VARCHAR(20) NOT NULL DEFAULT 'NONE' CHECK (no_show_fee_type IN ('NONE', 'FIXED', 'PERCENT_OF_DEPOSIT')),
    no_show_fee_value NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (no_show_fee_value >= 0),
    -- A fee larger than the deposit held: forget the difference, or record it as owed.
    shortfall_policy VARCHAR(20) NOT NULL DEFAULT 'WAIVE' CHECK (shortfall_policy IN ('WAIVE', 'RECORD_OUTSTANDING')),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE UNIQUE INDEX ux_reservation_payment_settings_branch ON reservation_payment_settings (branch_id) WHERE branch_id IS NOT NULL;
CREATE UNIQUE INDEX ux_reservation_payment_settings_default ON reservation_payment_settings ((branch_id IS NULL)) WHERE branch_id IS NULL;
INSERT INTO reservation_payment_settings (id) VALUES (gen_random_uuid());

-- What a reservation owes and has paid. deposit_status is a cached summary; the ledger is the record.
ALTER TABLE reservations ADD COLUMN deposit_required NUMERIC(12, 2) NOT NULL DEFAULT 0;
ALTER TABLE reservations ADD COLUMN deposit_status VARCHAR(20) NOT NULL DEFAULT 'NONE'
    CHECK (deposit_status IN ('NONE', 'DUE', 'PAID', 'APPLIED', 'REFUNDED', 'RETAINED', 'PARTIALLY_REFUNDED'));
ALTER TABLE reservations ADD COLUMN payment_due_by TIMESTAMPTZ;
CREATE INDEX ix_reservations_payment_due ON reservations (payment_due_by) WHERE status = 'PENDING_PAYMENT';

-- A payment belongs to exactly one of an order or a reservation.
ALTER TABLE payments ALTER COLUMN order_id DROP NOT NULL;
ALTER TABLE payments ADD COLUMN reservation_id UUID REFERENCES reservations(id) ON DELETE RESTRICT;
ALTER TABLE payments ADD CONSTRAINT ck_payments_owner CHECK ((order_id IS NULL) <> (reservation_id IS NULL));
CREATE INDEX ix_payments_reservation ON payments (reservation_id) WHERE reservation_id IS NOT NULL;

-- Append-only money movements per reservation.
CREATE TABLE reservation_ledger (
    id UUID PRIMARY KEY,
    reservation_id UUID NOT NULL REFERENCES reservations(id) ON DELETE RESTRICT,
    entry_type VARCHAR(20) NOT NULL CHECK (entry_type IN ('DEPOSIT_RECEIVED', 'DEPOSIT_APPLIED', 'DEPOSIT_REFUNDED',
                                                          'FEE_RETAINED', 'FEE_OUTSTANDING', 'FEE_WAIVED')),
    amount NUMERIC(12, 2) NOT NULL CHECK (amount >= 0),
    payment_id UUID REFERENCES payments(id) ON DELETE SET NULL,
    order_id UUID REFERENCES orders(id) ON DELETE SET NULL,
    note VARCHAR(500),
    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX ix_reservation_ledger_reservation ON reservation_ledger (reservation_id, created_at);
CREATE INDEX ix_reservation_ledger_created ON reservation_ledger (created_at);
-- One receipt per deposit payment, so a replayed webhook can never count a deposit twice.
CREATE UNIQUE INDEX ux_reservation_ledger_received ON reservation_ledger (payment_id) WHERE entry_type = 'DEPOSIT_RECEIVED';

-- A deposit is taken off one bill, once.
CREATE TABLE reservation_deposit_applications (
    id UUID PRIMARY KEY,
    reservation_id UUID NOT NULL REFERENCES reservations(id) ON DELETE RESTRICT,
    order_id UUID NOT NULL REFERENCES orders(id) ON DELETE RESTRICT,
    payment_id UUID NOT NULL REFERENCES payments(id) ON DELETE RESTRICT,
    amount NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    applied_by UUID REFERENCES users(id) ON DELETE SET NULL,
    applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_reservation_deposit_applications_reservation UNIQUE (reservation_id)
);
CREATE INDEX ix_reservation_deposit_applications_order ON reservation_deposit_applications (order_id);
