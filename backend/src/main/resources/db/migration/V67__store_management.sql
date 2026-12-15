-- Complete store management: suppliers, two-step supplier receiving with discrepancies and documents,
-- requisition approval modes, signed waybill copies and requisition completion.
-- users.role is a plain VARCHAR, so the new STORE role needs no schema change.

-- ------------------------------------------------------------------ suppliers
CREATE TABLE store_suppliers (
    id UUID PRIMARY KEY,
    name VARCHAR(160) NOT NULL,
    contact_person VARCHAR(160),
    phone VARCHAR(30),
    email VARCHAR(160),
    address VARCHAR(500),
    tax_id VARCHAR(60),
    notes VARCHAR(1000),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX uq_store_suppliers_name ON store_suppliers (LOWER(name));

-- Every supplier named on an earlier delivery becomes a supplier record, so its history is kept.
INSERT INTO store_suppliers (id, name, created_at, updated_at)
SELECT gen_random_uuid(), MIN(TRIM(supplier)), MIN(received_at), MIN(received_at)
FROM store_goods_receipts
WHERE TRIM(supplier) <> ''
GROUP BY LOWER(TRIM(supplier));

-- ------------------------------------------------------------------ supplier receiving
ALTER TABLE store_goods_receipts
    ADD COLUMN supplier_id UUID REFERENCES store_suppliers(id) ON DELETE RESTRICT,
    ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'CONFIRMED' CHECK (status IN ('DRAFT', 'CONFIRMED', 'CANCELLED')),
    ADD COLUMN invoice_no VARCHAR(80),
    ADD COLUMN delivery_note_no VARCHAR(80),
    ADD COLUMN received_on DATE,
    ADD COLUMN recorded_by UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN confirmed_by UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN confirmed_at TIMESTAMPTZ,
    ADD COLUMN cancelled_by UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN cancelled_at TIMESTAMPTZ,
    ADD COLUMN cancel_reason VARCHAR(500),
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

-- Earlier deliveries were posted on entry: they were recorded and confirmed by the same person at the same time.
UPDATE store_goods_receipts r SET
    supplier_id = s.id,
    invoice_no = r.supplier_reference,
    received_on = (r.received_at AT TIME ZONE 'Africa/Accra')::date,
    recorded_by = r.received_by,
    confirmed_by = r.received_by,
    confirmed_at = r.received_at
FROM store_suppliers s
WHERE LOWER(s.name) = LOWER(TRIM(r.supplier));

-- One supplier invoice is processed once (cancelled drafts do not count).
CREATE UNIQUE INDEX uq_store_goods_receipts_invoice
    ON store_goods_receipts (supplier_id, LOWER(invoice_no))
    WHERE invoice_no IS NOT NULL AND status <> 'CANCELLED';
CREATE INDEX idx_store_goods_receipts_supplier ON store_goods_receipts (supplier_id, received_at);
CREATE INDEX idx_store_goods_receipts_status ON store_goods_receipts (status, created_at);

-- Lines: what was ordered, what physically arrived, and what was refused. Only the accepted quantity (the existing
-- quantity column) goes into stock, so a line refused in full has an accepted quantity of 0.
ALTER TABLE store_goods_receipt_items DROP CONSTRAINT IF EXISTS store_goods_receipt_items_quantity_check;
ALTER TABLE store_goods_receipt_items DROP CONSTRAINT IF EXISTS store_goods_receipt_items_quantity_base_check;
ALTER TABLE store_goods_receipt_items
    ADD CONSTRAINT ck_store_receipt_items_quantity CHECK (quantity >= 0 AND quantity_base >= 0),
    ADD COLUMN quantity_ordered NUMERIC(14, 3) CHECK (quantity_ordered IS NULL OR quantity_ordered >= 0),
    ADD COLUMN quantity_received NUMERIC(14, 3) CHECK (quantity_received IS NULL OR quantity_received >= 0),
    ADD COLUMN quantity_damaged NUMERIC(14, 3) NOT NULL DEFAULT 0 CHECK (quantity_damaged >= 0),
    ADD COLUMN quantity_rejected NUMERIC(14, 3) NOT NULL DEFAULT 0 CHECK (quantity_rejected >= 0),
    ADD COLUMN batch_no VARCHAR(60),
    ADD COLUMN expiry_date DATE,
    ADD COLUMN remarks VARCHAR(500);
UPDATE store_goods_receipt_items SET quantity_received = quantity;

-- ------------------------------------------------------------------ store documents
-- Files attached to store records: supplier invoices and delivery notes on a receipt, signed waybill copies.
-- The bytes live in private storage (never served by URL); only the key is kept here.
CREATE TABLE store_documents (
    id UUID PRIMARY KEY,
    owner_type VARCHAR(20) NOT NULL CHECK (owner_type IN ('GOODS_RECEIPT', 'WAYBILL')),
    owner_id UUID NOT NULL,
    kind VARCHAR(30) NOT NULL CHECK (kind IN ('INVOICE', 'DELIVERY_NOTE', 'OTHER', 'SIGNED_WAYBILL')),
    file_name VARCHAR(200) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    size_bytes BIGINT NOT NULL CHECK (size_bytes > 0),
    sha256 VARCHAR(64) NOT NULL,
    storage_key VARCHAR(64) NOT NULL UNIQUE,
    -- ACTIVE: current; REJECTED: a signed copy the store refused (kept as history).
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'REJECTED')),
    review_note VARCHAR(500),
    reviewed_by UUID REFERENCES users(id) ON DELETE SET NULL,
    reviewed_at TIMESTAMPTZ,
    uploaded_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    uploaded_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_store_documents_owner ON store_documents (owner_type, owner_id, uploaded_at);

-- ------------------------------------------------------------------ approval modes
ALTER TABLE store_settings
    ADD COLUMN requisition_approval_mode VARCHAR(20) NOT NULL DEFAULT 'MANAGER'
        CHECK (requisition_approval_mode IN ('MANAGER', 'STORE', 'NONE')),
    ADD COLUMN require_signed_waybill BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

-- The mode in force when a requisition was submitted. Requisitions submitted before this change keep the rule they
-- were raised under (NULL: anyone holding the approve permission decides), so nothing in progress changes silently.
ALTER TABLE store_requisitions
    ADD COLUMN approval_mode VARCHAR(20) CHECK (approval_mode IS NULL OR approval_mode IN ('MANAGER', 'STORE', 'NONE')),
    ADD COLUMN completed_at TIMESTAMPTZ;
ALTER TABLE store_requisitions DROP CONSTRAINT IF EXISTS store_requisitions_status_check;
ALTER TABLE store_requisitions ADD CONSTRAINT ck_store_requisitions_status CHECK (status IN ('DRAFT', 'SUBMITTED',
    'PENDING_APPROVAL', 'APPROVED', 'PARTIALLY_ISSUED', 'ISSUED', 'COMPLETED', 'REJECTED', 'CANCELLED'));

-- ------------------------------------------------------------------ signed waybills
-- AWAITING_SIGNED_COPY -> SIGNED_COPY_UPLOADED -> COMPLETED (store accepts the copy, or an authorised exception).
-- Waybills issued before this change did not need a paper copy: they are NOT_REQUIRED.
ALTER TABLE store_waybills
    ADD COLUMN document_status VARCHAR(30) NOT NULL DEFAULT 'NOT_REQUIRED'
        CHECK (document_status IN ('NOT_REQUIRED', 'AWAITING_SIGNED_COPY', 'SIGNED_COPY_UPLOADED', 'COMPLETED')),
    ADD COLUMN completed_by UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN completed_at TIMESTAMPTZ,
    ADD COLUMN completion_exception VARCHAR(500);
CREATE INDEX idx_store_waybills_document_status ON store_waybills (document_status, issued_at);

-- ------------------------------------------------------------------ returns of consumables
-- A return line points at the loan it clears (returnable items) or, for items issued for consumption, at the waybill
-- line it came from, so every return stays tied to its original issue.
ALTER TABLE store_return_items ALTER COLUMN obligation_id DROP NOT NULL;
ALTER TABLE store_return_items
    ADD COLUMN waybill_item_id UUID REFERENCES store_waybill_items(id) ON DELETE RESTRICT,
    ADD CONSTRAINT ck_store_return_items_source CHECK (obligation_id IS NOT NULL OR waybill_item_id IS NOT NULL);
CREATE INDEX idx_store_return_items_waybill_item ON store_return_items (waybill_item_id);
