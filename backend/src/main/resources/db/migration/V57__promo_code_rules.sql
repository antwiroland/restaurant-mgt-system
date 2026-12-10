-- Module 4: promo code rules and redemption records. Extends the existing promo_codes table (V7).

-- Validity window start (expiry_date already exists).
ALTER TABLE promo_codes ADD COLUMN starts_at TIMESTAMPTZ;
-- How many times one customer (account or phone) may use the code. NULL = no per-customer limit.
ALTER TABLE promo_codes ADD COLUMN per_customer_limit INT;
-- Comma-separated order channels (POS, WEB, MOBILE, QR). NULL = every channel.
ALTER TABLE promo_codes ADD COLUMN channels VARCHAR(40);
-- Only the customers listed in promo_code_customers may use it.
ALTER TABLE promo_codes ADD COLUMN customer_specific BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE promo_codes ADD COLUMN updated_at TIMESTAMPTZ;

ALTER TABLE promo_codes ADD CONSTRAINT ck_promo_codes_discount_type
    CHECK (discount_type IN ('PERCENTAGE', 'FLAT', 'FREE_DELIVERY'));
ALTER TABLE promo_codes ADD CONSTRAINT ck_promo_codes_per_customer_limit
    CHECK (per_customer_limit IS NULL OR per_customer_limit >= 1);
ALTER TABLE promo_codes ADD CONSTRAINT ck_promo_codes_window
    CHECK (starts_at IS NULL OR expiry_date IS NULL OR starts_at < expiry_date);

-- Scopes. An empty scope table means "no restriction".
CREATE TABLE promo_code_branches (
    promo_code_id UUID NOT NULL REFERENCES promo_codes(id) ON DELETE CASCADE,
    branch_id UUID NOT NULL REFERENCES branches(id) ON DELETE CASCADE,
    PRIMARY KEY (promo_code_id, branch_id)
);
-- Item scope: when either table has rows, the discount only applies to matching order lines.
CREATE TABLE promo_code_menu_items (
    promo_code_id UUID NOT NULL REFERENCES promo_codes(id) ON DELETE CASCADE,
    menu_item_id UUID NOT NULL REFERENCES menu_items(id) ON DELETE CASCADE,
    PRIMARY KEY (promo_code_id, menu_item_id)
);
CREATE TABLE promo_code_categories (
    promo_code_id UUID NOT NULL REFERENCES promo_codes(id) ON DELETE CASCADE,
    category_id UUID NOT NULL REFERENCES categories(id) ON DELETE CASCADE,
    PRIMARY KEY (promo_code_id, category_id)
);
CREATE TABLE promo_code_customers (
    promo_code_id UUID NOT NULL REFERENCES promo_codes(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    PRIMARY KEY (promo_code_id, user_id)
);

-- One row per order that used a code. REVERSED when the order is cancelled or voided before payment.
CREATE TABLE promo_redemptions (
    id UUID PRIMARY KEY,
    promo_code_id UUID NOT NULL REFERENCES promo_codes(id) ON DELETE RESTRICT,
    order_id UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    customer_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    customer_phone VARCHAR(30),
    channel VARCHAR(10),
    branch_id UUID REFERENCES branches(id) ON DELETE SET NULL,
    discount_amount NUMERIC(12, 2) NOT NULL DEFAULT 0,
    delivery_fee_waived NUMERIC(12, 2) NOT NULL DEFAULT 0,
    status VARCHAR(10) NOT NULL CHECK (status IN ('APPLIED', 'REVERSED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    reversed_at TIMESTAMPTZ,
    CONSTRAINT ux_promo_redemptions_order UNIQUE (order_id)
);
CREATE INDEX ix_promo_redemptions_code_user ON promo_redemptions (promo_code_id, customer_user_id) WHERE status = 'APPLIED';
CREATE INDEX ix_promo_redemptions_code_phone ON promo_redemptions (promo_code_id, customer_phone) WHERE status = 'APPLIED';
CREATE INDEX ix_promo_redemptions_created ON promo_redemptions (created_at);

-- Free-delivery codes waive the delivery fee instead of discounting items (taxes and service charge stay correct).
ALTER TABLE orders ADD COLUMN delivery_fee_waived NUMERIC(12, 2) NOT NULL DEFAULT 0;

-- Backfill redemptions for orders that already used a code, so reports and per-customer limits see them.
INSERT INTO promo_redemptions (id, promo_code_id, order_id, customer_user_id, customer_phone, channel, branch_id,
                               discount_amount, status, created_at, reversed_at)
SELECT gen_random_uuid(), p.id, o.id, o.customer_user_id, o.customer_phone, o.channel, o.branch_id,
       o.promo_discount,
       CASE WHEN o.status IN ('CANCELLED', 'VOIDED') THEN 'REVERSED' ELSE 'APPLIED' END,
       o.created_at,
       CASE WHEN o.status IN ('CANCELLED', 'VOIDED') THEN o.updated_at END
FROM orders o
JOIN promo_codes p ON upper(p.code) = upper(o.promo_code)
WHERE o.promo_code IS NOT NULL;
