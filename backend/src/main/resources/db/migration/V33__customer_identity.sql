-- Customer identity across web, mobile and POS.
-- 1. Phones are stored in E.164 ("+233244123456"); Ghana is the default country.
-- 2. Orders keep a customer name/phone snapshot and the channel they came from.

CREATE OR REPLACE FUNCTION ce_normalize_phone(raw TEXT) RETURNS TEXT AS $$
DECLARE
    v    TEXT;
    intl BOOLEAN := FALSE;
    nsn  TEXT;
BEGIN
    IF raw IS NULL THEN
        RETURN NULL;
    END IF;
    v := regexp_replace(btrim(raw), '[[:space:]()./-]', '', 'g');
    IF left(v, 1) = '+' THEN
        intl := TRUE;
        v := substr(v, 2);
    ELSIF left(v, 2) = '00' THEN
        intl := TRUE;
        v := substr(v, 3);
    END IF;
    IF v = '' OR v !~ '^[0-9]+$' THEN
        RETURN NULL;
    END IF;
    IF NOT intl THEN
        IF length(v) = 10 AND left(v, 1) = '0' AND substr(v, 2) ~ '^[235][0-9]{8}$' THEN
            RETURN '+233' || substr(v, 2);
        END IF;
        IF v ~ '^[235][0-9]{8}$' THEN
            RETURN '+233' || v;
        END IF;
        IF left(v, 3) <> '233' THEN
            RETURN NULL;
        END IF;
    END IF;
    IF left(v, 3) = '233' THEN
        nsn := substr(v, 4);
        IF length(nsn) = 10 AND left(nsn, 1) = '0' THEN
            nsn := substr(nsn, 2);
        END IF;
        IF nsn ~ '^[235][0-9]{8}$' THEN
            RETURN '+233' || nsn;
        END IF;
        RETURN NULL;
    END IF;
    IF left(v, 1) = '0' OR length(v) < 8 OR length(v) > 15 THEN
        RETURN NULL;
    END IF;
    RETURN '+' || v;
END;
$$ LANGUAGE plpgsql IMMUTABLE;

-- Users: normalise where the result is unambiguous. When two accounts collapse onto the same number,
-- only the verified/oldest one is rewritten; the other keeps its stored value (login falls back to it).
WITH candidates AS (
    SELECT id,
           ce_normalize_phone(phone) AS e164,
           ROW_NUMBER() OVER (PARTITION BY ce_normalize_phone(phone)
                              ORDER BY (phone_verified_at IS NULL), created_at) AS rn
    FROM users
)
UPDATE users u
SET phone = c.e164
FROM candidates c
WHERE u.id = c.id
  AND c.e164 IS NOT NULL
  AND c.e164 <> u.phone
  AND c.rn = 1
  AND NOT EXISTS (SELECT 1 FROM users o WHERE o.phone = c.e164 AND o.id <> u.id);

UPDATE reservations
SET customer_phone = ce_normalize_phone(customer_phone)
WHERE ce_normalize_phone(customer_phone) IS NOT NULL
  AND ce_normalize_phone(customer_phone) <> customer_phone;

ALTER TABLE orders ADD COLUMN customer_name VARCHAR(120);
ALTER TABLE orders ADD COLUMN customer_phone VARCHAR(20);
ALTER TABLE orders ADD COLUMN channel VARCHAR(10);

UPDATE orders o
SET customer_name  = u.name,
    customer_phone = u.phone
FROM users u
WHERE o.customer_user_id = u.id;

-- Historic channel is a best guess: staff-created -> POS, customer-owned -> MOBILE, anonymous dine-in -> QR.
UPDATE orders
SET channel = CASE
                  WHEN created_by_user_id IS NOT NULL THEN 'POS'
                  WHEN customer_user_id IS NOT NULL THEN 'MOBILE'
                  ELSE 'QR'
              END;

ALTER TABLE orders ADD CONSTRAINT chk_orders_channel CHECK (channel IN ('POS', 'WEB', 'MOBILE', 'QR'));

-- Guest records waiting to be claimed by the verified owner of the phone.
CREATE INDEX idx_orders_unclaimed_phone ON orders (customer_phone) WHERE customer_user_id IS NULL;
CREATE INDEX idx_reservations_unclaimed_phone ON reservations (customer_phone) WHERE customer_user_id IS NULL;
CREATE INDEX IF NOT EXISTS idx_reservations_customer_user ON reservations (customer_user_id);

DROP FUNCTION ce_normalize_phone(TEXT);
