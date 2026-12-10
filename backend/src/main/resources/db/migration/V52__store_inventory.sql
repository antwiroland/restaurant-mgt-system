-- Store & Inventory Management (phases 1 and 2): stores per branch, an item catalogue with units and conversions, a
-- transactional stock ledger, department requisitions with approval, issue waybills with recipient acknowledgement,
-- returnable-item tracking, returns, write-offs and quarantine.
--
-- This sits beside the existing kitchen "ingredients" stock (used by POS deduction), which is left unchanged. A store
-- item may point at an ingredient so the two can be joined up when recipes move to store stock.
--
-- Rules the schema enforces:
--   * every quantity change is a row in store_stock_movements; balances are only ever moved together with a movement;
--   * movements are append-only (UPDATE/DELETE raise an error), corrections are reversal movements;
--   * balances never go negative (CHECK), and are locked (SELECT ... FOR UPDATE) by the service while changed;
--   * document numbers are unique, and each issue/return carries a client request key so a retried submit is a no-op.

-- ------------------------------------------------------------------ permissions
CREATE TABLE store_user_permissions (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    permission VARCHAR(50) NOT NULL,
    granted_by UUID REFERENCES users(id) ON DELETE SET NULL,
    granted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, permission)
);

-- ------------------------------------------------------------------ settings (one row)
CREATE TABLE store_settings (
    id INT PRIMARY KEY CHECK (id = 1),
    require_department_endorsement BOOLEAN NOT NULL DEFAULT FALSE,
    allow_self_approval BOOLEAN NOT NULL DEFAULT FALSE,
    default_return_days INT NOT NULL DEFAULT 7 CHECK (default_return_days BETWEEN 0 AND 365),
    expiry_warning_days INT NOT NULL DEFAULT 30 CHECK (expiry_warning_days BETWEEN 0 AND 365),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
INSERT INTO store_settings (id) VALUES (1);

-- ------------------------------------------------------------------ document numbers
CREATE TABLE store_document_sequences (
    doc_type VARCHAR(20) PRIMARY KEY,
    next_value BIGINT NOT NULL DEFAULT 1 CHECK (next_value > 0)
);
INSERT INTO store_document_sequences (doc_type) VALUES ('REQUISITION'), ('WAYBILL'), ('RETURN'), ('WRITE_OFF'), ('ADJUSTMENT');

-- ------------------------------------------------------------------ reference data
CREATE TABLE store_units (
    id UUID PRIMARY KEY,
    code VARCHAR(12) NOT NULL,
    name VARCHAR(60) NOT NULL,
    allows_decimal BOOLEAN NOT NULL DEFAULT FALSE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE UNIQUE INDEX ux_store_units_code ON store_units (lower(code));

INSERT INTO store_units (id, code, name, allows_decimal) VALUES
    ('d1000000-0000-0000-0000-000000000001', 'PCS', 'Piece', FALSE),
    ('d1000000-0000-0000-0000-000000000002', 'BTL', 'Bottle', FALSE),
    ('d1000000-0000-0000-0000-000000000003', 'CTN', 'Carton', FALSE),
    ('d1000000-0000-0000-0000-000000000004', 'KG', 'Kilogram', TRUE),
    ('d1000000-0000-0000-0000-000000000005', 'G', 'Gram', TRUE),
    ('d1000000-0000-0000-0000-000000000006', 'L', 'Litre', TRUE),
    ('d1000000-0000-0000-0000-000000000007', 'ML', 'Millilitre', TRUE),
    ('d1000000-0000-0000-0000-000000000008', 'PKT', 'Packet', FALSE),
    ('d1000000-0000-0000-0000-000000000009', 'BAG', 'Bag', FALSE),
    ('d1000000-0000-0000-0000-000000000010', 'BOX', 'Box', FALSE),
    ('d1000000-0000-0000-0000-000000000011', 'SET', 'Set', FALSE),
    ('d1000000-0000-0000-0000-000000000012', 'CYL', 'Cylinder', FALSE),
    ('d1000000-0000-0000-0000-000000000013', 'ROLL', 'Roll', FALSE),
    ('d1000000-0000-0000-0000-000000000014', 'CRATE', 'Crate', FALSE),
    ('d1000000-0000-0000-0000-000000000015', 'GAL', 'Gallon', TRUE);

CREATE TABLE store_categories (
    id UUID PRIMARY KEY,
    code VARCHAR(30) NOT NULL,
    name VARCHAR(80) NOT NULL,
    parent_id UUID REFERENCES store_categories(id) ON DELETE RESTRICT,
    description VARCHAR(500),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE UNIQUE INDEX ux_store_categories_code ON store_categories (lower(code));

INSERT INTO store_categories (id, code, name) VALUES
    ('d2000000-0000-0000-0000-000000000001', 'FOOD', 'Food ingredients'),
    ('d2000000-0000-0000-0000-000000000002', 'BEV', 'Beverages'),
    ('d2000000-0000-0000-0000-000000000003', 'ALC', 'Alcoholic beverages'),
    ('d2000000-0000-0000-0000-000000000004', 'CLEAN', 'Cleaning supplies'),
    ('d2000000-0000-0000-0000-000000000005', 'KEQUIP', 'Kitchen equipment'),
    ('d2000000-0000-0000-0000-000000000006', 'UTENSIL', 'Kitchen utensils'),
    ('d2000000-0000-0000-0000-000000000007', 'PACK', 'Packaging materials'),
    ('d2000000-0000-0000-0000-000000000008', 'STAT', 'Stationery'),
    ('d2000000-0000-0000-0000-000000000009', 'MAINT', 'Maintenance supplies'),
    ('d2000000-0000-0000-0000-000000000010', 'GEN', 'General supplies');

-- ------------------------------------------------------------------ stores
CREATE TABLE stores (
    id UUID PRIMARY KEY,
    code VARCHAR(20) NOT NULL,
    name VARCHAR(120) NOT NULL,
    branch_id UUID REFERENCES branches(id) ON DELETE RESTRICT,
    store_type VARCHAR(20) NOT NULL DEFAULT 'CENTRAL' CHECK (store_type IN ('CENTRAL', 'DEPARTMENTAL')),
    parent_store_id UUID REFERENCES stores(id) ON DELETE SET NULL,
    description VARCHAR(500),
    manager_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    keeper_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    storage_location VARCHAR(160),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE UNIQUE INDEX ux_stores_code ON stores (lower(code));
CREATE INDEX idx_stores_branch ON stores (branch_id, active);

-- Departments a store serves. A store with no rows serves every department of its branch (a central store).
CREATE TABLE store_departments (
    store_id UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    department_id UUID NOT NULL REFERENCES hr_departments(id) ON DELETE CASCADE,
    PRIMARY KEY (store_id, department_id)
);

-- ------------------------------------------------------------------ items
CREATE TABLE store_items (
    id UUID PRIMARY KEY,
    sku VARCHAR(40) NOT NULL,
    barcode VARCHAR(64),
    name VARCHAR(160) NOT NULL,
    description VARCHAR(1000),
    category_id UUID NOT NULL REFERENCES store_categories(id) ON DELETE RESTRICT,
    subcategory_id UUID REFERENCES store_categories(id) ON DELETE RESTRICT,
    base_unit_id UUID NOT NULL REFERENCES store_units(id) ON DELETE RESTRICT,
    purchase_unit_id UUID REFERENCES store_units(id) ON DELETE RESTRICT,
    cost_price NUMERIC(14, 4) CHECK (cost_price IS NULL OR cost_price >= 0),
    min_level NUMERIC(14, 3) NOT NULL DEFAULT 0 CHECK (min_level >= 0),
    max_level NUMERIC(14, 3) CHECK (max_level IS NULL OR max_level >= 0),
    reorder_level NUMERIC(14, 3) NOT NULL DEFAULT 0 CHECK (reorder_level >= 0),
    preferred_supplier VARCHAR(160),
    storage_location VARCHAR(160),
    batch_tracked BOOLEAN NOT NULL DEFAULT FALSE,
    expiry_tracked BOOLEAN NOT NULL DEFAULT FALSE,
    classification VARCHAR(20) NOT NULL DEFAULT 'NON_RETURNABLE' CHECK (classification IN ('RETURNABLE', 'NON_RETURNABLE')),
    default_return_days INT CHECK (default_return_days IS NULL OR default_return_days BETWEEN 0 AND 365),
    ingredient_id UUID REFERENCES ingredients(id) ON DELETE SET NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE UNIQUE INDEX ux_store_items_sku ON store_items (lower(sku));
CREATE UNIQUE INDEX ux_store_items_barcode ON store_items (barcode) WHERE barcode IS NOT NULL;
CREATE INDEX idx_store_items_category ON store_items (category_id, active);
CREATE INDEX idx_store_items_name ON store_items (lower(name));

-- Other units an item is counted in, as base units per one of that unit (1 carton = 24 bottles -> factor 24).
CREATE TABLE store_item_units (
    id UUID PRIMARY KEY,
    item_id UUID NOT NULL REFERENCES store_items(id) ON DELETE CASCADE,
    unit_id UUID NOT NULL REFERENCES store_units(id) ON DELETE RESTRICT,
    factor NUMERIC(14, 4) NOT NULL CHECK (factor > 0),
    UNIQUE (item_id, unit_id)
);

-- ------------------------------------------------------------------ balances and ledger
-- Quantities are in the item's base unit. available: in the store and issuable; quarantine: damaged or doubtful stock
-- awaiting review (never issued); on_loan: returnable stock issued out and not yet back or written off.
CREATE TABLE store_balances (
    id UUID PRIMARY KEY,
    store_id UUID NOT NULL REFERENCES stores(id) ON DELETE RESTRICT,
    item_id UUID NOT NULL REFERENCES store_items(id) ON DELETE RESTRICT,
    available NUMERIC(14, 3) NOT NULL DEFAULT 0 CHECK (available >= 0),
    quarantine NUMERIC(14, 3) NOT NULL DEFAULT 0 CHECK (quarantine >= 0),
    on_loan NUMERIC(14, 3) NOT NULL DEFAULT 0 CHECK (on_loan >= 0),
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (store_id, item_id)
);
CREATE INDEX idx_store_balances_item ON store_balances (item_id);

CREATE TABLE store_stock_movements (
    id UUID PRIMARY KEY,
    store_id UUID NOT NULL REFERENCES stores(id) ON DELETE RESTRICT,
    branch_id UUID REFERENCES branches(id) ON DELETE RESTRICT,
    item_id UUID NOT NULL REFERENCES store_items(id) ON DELETE RESTRICT,
    movement_type VARCHAR(30) NOT NULL CHECK (movement_type IN ('OPENING_BALANCE', 'GOODS_RECEIVED', 'STOCK_ISSUED',
        'STOCK_RETURNED', 'STOCK_TRANSFER_OUT', 'STOCK_TRANSFER_IN', 'POS_CONSUMPTION', 'WASTAGE', 'STOCK_ADJUSTMENT',
        'SUPPLIER_RETURN', 'WRITE_OFF', 'QUARANTINE_RELEASE', 'ISSUE_REVERSAL')),
    stock_state VARCHAR(20) NOT NULL CHECK (stock_state IN ('AVAILABLE', 'QUARANTINE', 'ON_LOAN')),
    quantity NUMERIC(14, 3) NOT NULL CHECK (quantity <> 0),
    unit_cost NUMERIC(14, 4),
    previous_balance NUMERIC(14, 3) NOT NULL,
    resulting_balance NUMERIC(14, 3) NOT NULL CHECK (resulting_balance >= 0),
    reference_type VARCHAR(30),
    reference_id UUID,
    reference_no VARCHAR(40),
    department_id UUID REFERENCES hr_departments(id) ON DELETE RESTRICT,
    reason VARCHAR(500),
    actor_user_id UUID REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (resulting_balance = previous_balance + quantity)
);
CREATE INDEX idx_store_movements_store_item ON store_stock_movements (store_id, item_id, created_at);
CREATE INDEX idx_store_movements_branch_created ON store_stock_movements (branch_id, created_at);
CREATE INDEX idx_store_movements_type_created ON store_stock_movements (movement_type, created_at);
CREATE INDEX idx_store_movements_reference ON store_stock_movements (reference_type, reference_id);

-- The ledger is append-only. A maintenance job that truly has to purge (for example a test database) sets
-- "store.allow_ledger_purge" to 'on' for its session.
CREATE OR REPLACE FUNCTION store_movements_immutable() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' AND coalesce(current_setting('store.allow_ledger_purge', true), '') = 'on' THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION 'store_stock_movements is append-only: record a reversal instead of changing history';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_store_movements_immutable
    BEFORE UPDATE OR DELETE ON store_stock_movements
    FOR EACH ROW EXECUTE FUNCTION store_movements_immutable();

-- ------------------------------------------------------------------ requisitions
CREATE TABLE store_requisitions (
    id UUID PRIMARY KEY,
    requisition_no VARCHAR(30) NOT NULL UNIQUE,
    branch_id UUID REFERENCES branches(id) ON DELETE RESTRICT,
    department_id UUID NOT NULL REFERENCES hr_departments(id) ON DELETE RESTRICT,
    store_id UUID NOT NULL REFERENCES stores(id) ON DELETE RESTRICT,
    requested_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    destination VARCHAR(160),
    required_date DATE,
    purpose VARCHAR(500) NOT NULL,
    notes VARCHAR(2000),
    status VARCHAR(20) NOT NULL CHECK (status IN ('DRAFT', 'SUBMITTED', 'PENDING_APPROVAL', 'APPROVED',
        'PARTIALLY_ISSUED', 'ISSUED', 'REJECTED', 'CANCELLED')),
    submitted_at TIMESTAMPTZ,
    endorsed_by UUID REFERENCES users(id) ON DELETE SET NULL,
    endorsed_at TIMESTAMPTZ,
    approved_by UUID REFERENCES users(id) ON DELETE SET NULL,
    approved_at TIMESTAMPTZ,
    rejected_by UUID REFERENCES users(id) ON DELETE SET NULL,
    rejected_at TIMESTAMPTZ,
    rejection_reason VARCHAR(500),
    cancelled_by UUID REFERENCES users(id) ON DELETE SET NULL,
    cancelled_at TIMESTAMPTZ,
    cancel_reason VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_store_requisitions_status ON store_requisitions (status, created_at);
CREATE INDEX idx_store_requisitions_store ON store_requisitions (store_id, status);
CREATE INDEX idx_store_requisitions_department ON store_requisitions (department_id, created_at);
CREATE INDEX idx_store_requisitions_requester ON store_requisitions (requested_by, created_at);

-- Quantities in the item's base unit. classification is copied from the item when the line is written, so later
-- changes to the item never rewrite the requisition, its waybills or its return obligations.
CREATE TABLE store_requisition_items (
    id UUID PRIMARY KEY,
    requisition_id UUID NOT NULL REFERENCES store_requisitions(id) ON DELETE CASCADE,
    line_no INT NOT NULL,
    item_id UUID NOT NULL REFERENCES store_items(id) ON DELETE RESTRICT,
    requested_qty NUMERIC(14, 3) NOT NULL CHECK (requested_qty > 0),
    approved_qty NUMERIC(14, 3) CHECK (approved_qty IS NULL OR approved_qty >= 0),
    issued_qty NUMERIC(14, 3) NOT NULL DEFAULT 0 CHECK (issued_qty >= 0),
    cancelled_qty NUMERIC(14, 3) NOT NULL DEFAULT 0 CHECK (cancelled_qty >= 0),
    classification VARCHAR(20) NOT NULL CHECK (classification IN ('RETURNABLE', 'NON_RETURNABLE')),
    classification_overridden BOOLEAN NOT NULL DEFAULT FALSE,
    override_reason VARCHAR(500),
    expected_return_date DATE,
    notes VARCHAR(500),
    UNIQUE (requisition_id, line_no),
    CHECK (NOT classification_overridden OR override_reason IS NOT NULL),
    CHECK (approved_qty IS NULL OR issued_qty + cancelled_qty <= approved_qty)
);
CREATE INDEX idx_store_requisition_items_item ON store_requisition_items (item_id);

-- Every workflow step on a store document: who, when, what, and why.
CREATE TABLE store_approvals (
    id UUID PRIMARY KEY,
    document_type VARCHAR(20) NOT NULL,
    document_id UUID NOT NULL,
    action VARCHAR(30) NOT NULL,
    actor_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    comment VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_store_approvals_document ON store_approvals (document_type, document_id, created_at);

-- ------------------------------------------------------------------ waybills
CREATE TABLE store_waybills (
    id UUID PRIMARY KEY,
    waybill_no VARCHAR(30) NOT NULL UNIQUE,
    requisition_id UUID NOT NULL REFERENCES store_requisitions(id) ON DELETE RESTRICT,
    branch_id UUID REFERENCES branches(id) ON DELETE RESTRICT,
    store_id UUID NOT NULL REFERENCES stores(id) ON DELETE RESTRICT,
    department_id UUID NOT NULL REFERENCES hr_departments(id) ON DELETE RESTRICT,
    issued_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    issued_by_name VARCHAR(160) NOT NULL,
    issued_by_staff_no VARCHAR(30),
    issued_at TIMESTAMPTZ NOT NULL,
    recipient_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    recipient_name VARCHAR(160) NOT NULL,
    recipient_staff_no VARCHAR(30),
    status VARCHAR(30) NOT NULL CHECK (status IN ('PENDING_ACKNOWLEDGEMENT', 'ACKNOWLEDGED', 'REVERSED')),
    acknowledged_at TIMESTAMPTZ,
    acknowledgement_method VARCHAR(20) CHECK (acknowledgement_method IS NULL OR acknowledgement_method IN ('OWN_SESSION', 'RECIPIENT_PIN')),
    content_hash VARCHAR(64),
    reversed_by UUID REFERENCES users(id) ON DELETE SET NULL,
    reversed_at TIMESTAMPTZ,
    reversal_reason VARCHAR(500),
    print_count INT NOT NULL DEFAULT 0,
    last_printed_at TIMESTAMPTZ,
    notes VARCHAR(1000),
    request_key VARCHAR(80) NOT NULL UNIQUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (status <> 'ACKNOWLEDGED' OR (acknowledged_at IS NOT NULL AND content_hash IS NOT NULL))
);
CREATE INDEX idx_store_waybills_requisition ON store_waybills (requisition_id);
CREATE INDEX idx_store_waybills_recipient ON store_waybills (recipient_user_id, status);
CREATE INDEX idx_store_waybills_store_issued ON store_waybills (store_id, issued_at);

CREATE TABLE store_waybill_items (
    id UUID PRIMARY KEY,
    waybill_id UUID NOT NULL REFERENCES store_waybills(id) ON DELETE RESTRICT,
    requisition_item_id UUID NOT NULL REFERENCES store_requisition_items(id) ON DELETE RESTRICT,
    line_no INT NOT NULL,
    item_id UUID NOT NULL REFERENCES store_items(id) ON DELETE RESTRICT,
    item_code VARCHAR(40) NOT NULL,
    item_name VARCHAR(160) NOT NULL,
    category_name VARCHAR(80),
    unit_code VARCHAR(12) NOT NULL,
    classification VARCHAR(20) NOT NULL CHECK (classification IN ('RETURNABLE', 'NON_RETURNABLE')),
    qty_requested NUMERIC(14, 3) NOT NULL,
    qty_approved NUMERIC(14, 3) NOT NULL,
    qty_issued NUMERIC(14, 3) NOT NULL CHECK (qty_issued > 0),
    unit_cost NUMERIC(14, 4),
    expected_return_date DATE,
    UNIQUE (waybill_id, line_no),
    CHECK (classification = 'NON_RETURNABLE' OR expected_return_date IS NOT NULL)
);

-- The recipient's own signature, captured on their session or on the store terminal after their PIN was checked.
CREATE TABLE store_waybill_signatures (
    id UUID PRIMARY KEY,
    waybill_id UUID NOT NULL UNIQUE REFERENCES store_waybills(id) ON DELETE RESTRICT,
    signer_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    signer_name VARCHAR(160) NOT NULL,
    image_png BYTEA NOT NULL,
    image_sha256 VARCHAR(64) NOT NULL,
    captured_by_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    ip_address VARCHAR(45),
    user_agent VARCHAR(300),
    signed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ------------------------------------------------------------------ returnable stock
CREATE TABLE store_return_obligations (
    id UUID PRIMARY KEY,
    waybill_item_id UUID NOT NULL UNIQUE REFERENCES store_waybill_items(id) ON DELETE RESTRICT,
    waybill_id UUID NOT NULL REFERENCES store_waybills(id) ON DELETE RESTRICT,
    requisition_id UUID NOT NULL REFERENCES store_requisitions(id) ON DELETE RESTRICT,
    item_id UUID NOT NULL REFERENCES store_items(id) ON DELETE RESTRICT,
    store_id UUID NOT NULL REFERENCES stores(id) ON DELETE RESTRICT,
    branch_id UUID REFERENCES branches(id) ON DELETE RESTRICT,
    department_id UUID NOT NULL REFERENCES hr_departments(id) ON DELETE RESTRICT,
    recipient_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    qty_issued NUMERIC(14, 3) NOT NULL CHECK (qty_issued > 0),
    qty_returned NUMERIC(14, 3) NOT NULL DEFAULT 0 CHECK (qty_returned >= 0),
    qty_written_off NUMERIC(14, 3) NOT NULL DEFAULT 0 CHECK (qty_written_off >= 0),
    qty_outstanding NUMERIC(14, 3) NOT NULL CHECK (qty_outstanding >= 0),
    expected_return_date DATE NOT NULL,
    last_returned_at TIMESTAMPTZ,
    status VARCHAR(30) NOT NULL CHECK (status IN ('OUTSTANDING', 'PARTIALLY_RETURNED', 'FULLY_RETURNED',
        'CLOSED_WITH_WRITE_OFF', 'CANCELLED')),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (status = 'CANCELLED' OR qty_outstanding = qty_issued - qty_returned - qty_written_off)
);
CREATE INDEX idx_store_obligations_open ON store_return_obligations (status, expected_return_date);
CREATE INDEX idx_store_obligations_recipient ON store_return_obligations (recipient_user_id, status);
CREATE INDEX idx_store_obligations_department ON store_return_obligations (department_id, status);

CREATE TABLE store_returns (
    id UUID PRIMARY KEY,
    return_no VARCHAR(30) NOT NULL UNIQUE,
    store_id UUID NOT NULL REFERENCES stores(id) ON DELETE RESTRICT,
    branch_id UUID REFERENCES branches(id) ON DELETE RESTRICT,
    department_id UUID REFERENCES hr_departments(id) ON DELETE SET NULL,
    returned_by_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    returned_by_name VARCHAR(160) NOT NULL,
    received_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    received_at TIMESTAMPTZ NOT NULL,
    notes VARCHAR(1000),
    request_key VARCHAR(80) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_store_returns_store ON store_returns (store_id, received_at);

CREATE TABLE store_return_items (
    id UUID PRIMARY KEY,
    return_id UUID NOT NULL REFERENCES store_returns(id) ON DELETE RESTRICT,
    obligation_id UUID NOT NULL REFERENCES store_return_obligations(id) ON DELETE RESTRICT,
    waybill_id UUID NOT NULL REFERENCES store_waybills(id) ON DELETE RESTRICT,
    item_id UUID NOT NULL REFERENCES store_items(id) ON DELETE RESTRICT,
    quantity NUMERIC(14, 3) NOT NULL CHECK (quantity > 0),
    item_condition VARCHAR(20) NOT NULL CHECK (item_condition IN ('GOOD', 'DAMAGED', 'INCOMPLETE', 'UNUSABLE')),
    notes VARCHAR(500)
);
CREATE INDEX idx_store_return_items_obligation ON store_return_items (obligation_id);

-- Missing, lost or damaged stock taken off the books, only once a second person approved it.
CREATE TABLE store_write_offs (
    id UUID PRIMARY KEY,
    write_off_no VARCHAR(30) NOT NULL UNIQUE,
    source VARCHAR(20) NOT NULL CHECK (source IN ('OBLIGATION', 'QUARANTINE')),
    obligation_id UUID REFERENCES store_return_obligations(id) ON DELETE RESTRICT,
    store_id UUID NOT NULL REFERENCES stores(id) ON DELETE RESTRICT,
    branch_id UUID REFERENCES branches(id) ON DELETE RESTRICT,
    item_id UUID NOT NULL REFERENCES store_items(id) ON DELETE RESTRICT,
    quantity NUMERIC(14, 3) NOT NULL CHECK (quantity > 0),
    kind VARCHAR(20) NOT NULL CHECK (kind IN ('MISSING', 'LOST', 'DAMAGED', 'UNUSABLE', 'EXPIRED')),
    reason VARCHAR(500) NOT NULL,
    comments VARCHAR(1000),
    responsible_department_id UUID REFERENCES hr_departments(id) ON DELETE SET NULL,
    responsible_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    unit_cost NUMERIC(14, 4),
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING_APPROVAL', 'APPROVED', 'REJECTED')),
    requested_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    requested_at TIMESTAMPTZ NOT NULL,
    decided_by UUID REFERENCES users(id) ON DELETE SET NULL,
    decided_at TIMESTAMPTZ,
    decision_comment VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0,
    CHECK (source <> 'OBLIGATION' OR obligation_id IS NOT NULL),
    CHECK (responsible_department_id IS NOT NULL OR responsible_user_id IS NOT NULL)
);
CREATE INDEX idx_store_write_offs_status ON store_write_offs (status, requested_at);
CREATE INDEX idx_store_write_offs_obligation ON store_write_offs (obligation_id);
