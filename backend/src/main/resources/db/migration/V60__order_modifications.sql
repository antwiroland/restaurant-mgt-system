-- Module 7: editing an order's items after it was placed.
-- edit_version is bumped by every edit; an edit must name the version it was made against, so two people editing
-- the same order cannot overwrite each other.
ALTER TABLE orders ADD COLUMN edit_version INT NOT NULL DEFAULT 0;

-- One row per saved edit: who, why, who approved, and the order before and after (lines and totals).
CREATE TABLE order_modifications (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    edit_version INT NOT NULL,
    actor_id UUID REFERENCES users(id) ON DELETE SET NULL,
    approved_by UUID REFERENCES users(id) ON DELETE SET NULL,
    reason VARCHAR(500),
    before_snapshot JSONB NOT NULL,
    after_snapshot JSONB NOT NULL,
    total_before NUMERIC(12, 2) NOT NULL,
    total_after NUMERIC(12, 2) NOT NULL,
    refunded_amount NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (refunded_amount >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_order_modifications_version UNIQUE (order_id, edit_version)
);
CREATE INDEX ix_order_modifications_created ON order_modifications (created_at);
