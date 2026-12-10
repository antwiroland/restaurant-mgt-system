-- Tracking codes for pickup and delivery orders ("TRK-XXXX-XXXX").
-- Stored as keyed HMAC (lookup) plus an AES-GCM copy so the owner and staff can see it again.
ALTER TABLE orders ADD COLUMN tracking_code_hash VARCHAR(64);
ALTER TABLE orders ADD COLUMN tracking_code_sealed VARCHAR(200);
CREATE UNIQUE INDEX ux_orders_tracking_code_hash ON orders (tracking_code_hash) WHERE tracking_code_hash IS NOT NULL;
