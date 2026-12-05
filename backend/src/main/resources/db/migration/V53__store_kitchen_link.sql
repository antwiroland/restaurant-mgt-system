-- Store <-> kitchen stock.
--
-- The store owns receiving (goods received notes, weighted-average cost) and storage. Kitchen stock (ingredients,
-- consumed by POS orders) is filled when a waybill for a store item linked to an ingredient is signed, at the store's
-- cost. A linked ingredient is no longer restocked directly in the kitchen.

-- 1. Link: how many ingredient units one base unit of the store item makes (1 KG bag of rice -> 1 kg; 1 crate -> 24).
ALTER TABLE store_items ADD COLUMN ingredient_factor NUMERIC(14, 6) NOT NULL DEFAULT 1 CHECK (ingredient_factor > 0);
-- An ingredient is supplied by at most one store item, so its kitchen cost has one source.
CREATE UNIQUE INDEX ux_store_items_ingredient ON store_items (ingredient_id) WHERE ingredient_id IS NOT NULL;

-- 2. Kitchen movements that came from the store keep the waybill number.
ALTER TABLE stock_movements ADD COLUMN reference_no VARCHAR(40);
CREATE INDEX idx_stock_movements_reference ON stock_movements (reference_no) WHERE reference_no IS NOT NULL;

-- 3. Store-room low-stock alerts fire once when an item drops to its reorder level, and re-arm when it is restocked.
ALTER TABLE store_balances ADD COLUMN low_stock_alerted BOOLEAN NOT NULL DEFAULT FALSE;

-- 4. Goods received notes.
INSERT INTO store_document_sequences (doc_type) VALUES ('GOODS_RECEIPT') ON CONFLICT (doc_type) DO NOTHING;

CREATE TABLE store_goods_receipts (
    id UUID PRIMARY KEY,
    receipt_no VARCHAR(30) NOT NULL UNIQUE,
    store_id UUID NOT NULL REFERENCES stores(id) ON DELETE RESTRICT,
    branch_id UUID REFERENCES branches(id) ON DELETE RESTRICT,
    supplier VARCHAR(160) NOT NULL,
    supplier_reference VARCHAR(80),
    notes VARCHAR(1000),
    total_value NUMERIC(14, 2) NOT NULL DEFAULT 0 CHECK (total_value >= 0),
    received_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    received_at TIMESTAMPTZ NOT NULL,
    request_key VARCHAR(80) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_store_goods_receipts_store ON store_goods_receipts (store_id, received_at);
CREATE INDEX idx_store_goods_receipts_branch ON store_goods_receipts (branch_id, received_at);

CREATE TABLE store_goods_receipt_items (
    id UUID PRIMARY KEY,
    receipt_id UUID NOT NULL REFERENCES store_goods_receipts(id) ON DELETE RESTRICT,
    line_no INT NOT NULL,
    item_id UUID NOT NULL REFERENCES store_items(id) ON DELETE RESTRICT,
    unit_id UUID NOT NULL REFERENCES store_units(id) ON DELETE RESTRICT,
    quantity NUMERIC(14, 3) NOT NULL CHECK (quantity > 0),
    quantity_base NUMERIC(14, 3) NOT NULL CHECK (quantity_base > 0),
    -- Price per unit as entered (per carton when receiving cartons) and per base unit.
    unit_cost NUMERIC(14, 4) NOT NULL CHECK (unit_cost >= 0),
    unit_cost_base NUMERIC(14, 4) NOT NULL CHECK (unit_cost_base >= 0),
    line_value NUMERIC(14, 2) NOT NULL CHECK (line_value >= 0),
    UNIQUE (receipt_id, line_no)
);
CREATE INDEX idx_store_goods_receipt_items_item ON store_goods_receipt_items (item_id);
