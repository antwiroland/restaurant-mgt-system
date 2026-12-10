-- Module 6: carts and POS tickets that survive navigation, reloads and device changes.
-- Both hold what the person was building, as opaque JSON. Prices in them are never trusted: orders are always
-- re-priced by the server, and nothing here creates orders, payments or stock movements.

-- A signed-in customer's cart, shared between web and mobile. One row per customer; `version` guards against two
-- devices overwriting each other.
CREATE TABLE customer_carts (
    user_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    payload JSONB NOT NULL,
    version BIGINT NOT NULL DEFAULT 1,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Parked POS tickets ("hold" / "resume").
CREATE TABLE pos_drafts (
    id UUID PRIMARY KEY,
    branch_id UUID REFERENCES branches(id) ON DELETE CASCADE,
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL,
    label VARCHAR(80) NOT NULL,
    payload JSONB NOT NULL,
    item_count INT NOT NULL DEFAULT 0 CHECK (item_count >= 0),
    version BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX ix_pos_drafts_branch_updated ON pos_drafts (branch_id, updated_at DESC);
CREATE INDEX ix_pos_drafts_created_by ON pos_drafts (created_by);
