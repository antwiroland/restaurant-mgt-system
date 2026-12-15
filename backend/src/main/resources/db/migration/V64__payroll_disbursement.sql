-- Payroll disbursement through a payout provider, and encryption of payout account numbers at rest.

-- Encrypted values (enc:v1:<key>:<base64>) are longer than the plain numbers; the app encrypts existing rows at startup.
ALTER TABLE hr_employees ALTER COLUMN bank_account_number TYPE VARCHAR(255);
ALTER TABLE hr_employees ALTER COLUMN momo_number TYPE VARCHAR(255);
-- The provider's code for the employee's bank, chosen from the provider's bank list (needed to create a recipient).
ALTER TABLE hr_employees ADD COLUMN bank_code VARCHAR(20);

-- One batch pays some or all unpaid payslips of a finalized payroll run.
-- DRAFT -> PENDING_APPROVAL -> APPROVED -> PROCESSING -> SUCCESSFUL | FAILED (some payments failed or were reversed);
-- CANCELLED before anything is sent.
CREATE TABLE hr_payout_batches (
    id UUID PRIMARY KEY,
    batch_number VARCHAR(30) NOT NULL UNIQUE,
    run_id UUID NOT NULL REFERENCES hr_payroll_runs(id),
    branch_id UUID NOT NULL REFERENCES branches(id),
    status VARCHAR(20) NOT NULL
        CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'PROCESSING', 'SUCCESSFUL', 'FAILED', 'CANCELLED')),
    provider VARCHAR(20) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    total_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    item_count INT NOT NULL DEFAULT 0,
    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    submitted_by UUID REFERENCES users(id) ON DELETE SET NULL,
    submitted_at TIMESTAMPTZ,
    approved_by UUID REFERENCES users(id) ON DELETE SET NULL,
    approved_at TIMESTAMPTZ,
    decision_note VARCHAR(500),
    started_by UUID REFERENCES users(id) ON DELETE SET NULL,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    cancelled_by UUID REFERENCES users(id) ON DELETE SET NULL,
    cancelled_at TIMESTAMPTZ,
    cancel_reason VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_payout_batches_run ON hr_payout_batches(run_id);
CREATE INDEX idx_payout_batches_status ON hr_payout_batches(status);

-- One payment to one employee for one payslip. QUEUED -> PROCESSING -> SUCCESSFUL | FAILED; SUCCESSFUL -> REVERSED;
-- CANCELLED when the batch is cancelled or HR pays a failed payment another way.
-- The destination is a snapshot taken when the batch is built (encrypted), with a keyed fingerprint so a change to the
-- employee's details after approval stops the payment instead of sending money somewhere unapproved.
CREATE TABLE hr_payout_items (
    id UUID PRIMARY KEY,
    batch_id UUID NOT NULL REFERENCES hr_payout_batches(id) ON DELETE CASCADE,
    payslip_id UUID NOT NULL REFERENCES hr_payslips(id),
    employee_id UUID NOT NULL REFERENCES hr_employees(id),
    amount NUMERIC(14, 2) NOT NULL CHECK (amount > 0),
    method VARCHAR(20) NOT NULL CHECK (method IN ('BANK', 'MOBILE_MONEY')),
    account_name VARCHAR(160) NOT NULL,
    account_number VARCHAR(255) NOT NULL,
    destination_code VARCHAR(20) NOT NULL,
    destination_label VARCHAR(160) NOT NULL,
    destination_fingerprint VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL
        CHECK (status IN ('QUEUED', 'PROCESSING', 'SUCCESSFUL', 'FAILED', 'REVERSED', 'CANCELLED')),
    attempt INT NOT NULL DEFAULT 1,
    -- Unique per attempt; the provider rejects a second transfer with the same reference.
    reference VARCHAR(60) NOT NULL UNIQUE,
    recipient_code VARCHAR(60),
    provider_transfer_code VARCHAR(60),
    provider_status VARCHAR(30),
    -- True while the outcome of the last provider call is not known: check the real status before anything else.
    status_unknown BOOLEAN NOT NULL DEFAULT FALSE,
    failure_reason VARCHAR(500),
    sent_at TIMESTAMPTZ,
    last_checked_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_payout_items_batch ON hr_payout_items(batch_id);
CREATE INDEX idx_payout_items_status ON hr_payout_items(status);
-- A payslip can be in at most one payment that is waiting, in flight or done.
CREATE UNIQUE INDEX ux_payout_items_active_payslip ON hr_payout_items(payslip_id)
    WHERE status IN ('QUEUED', 'PROCESSING', 'SUCCESSFUL');

-- Every provider call and callback for a payment, for audit and reconciliation (no account numbers).
CREATE TABLE hr_payout_events (
    id UUID PRIMARY KEY,
    item_id UUID NOT NULL REFERENCES hr_payout_items(id) ON DELETE CASCADE,
    reference VARCHAR(60) NOT NULL,
    action VARCHAR(20) NOT NULL CHECK (action IN ('RECIPIENT', 'SEND', 'VERIFY', 'CALLBACK', 'MANUAL')),
    outcome VARCHAR(20) NOT NULL,
    provider_status VARCHAR(30),
    message VARCHAR(500),
    provider_event_id VARCHAR(80),
    actor_id UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_payout_events_item ON hr_payout_events(item_id);
CREATE UNIQUE INDEX ux_payout_events_provider_event ON hr_payout_events(provider_event_id) WHERE provider_event_id IS NOT NULL;
