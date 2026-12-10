-- Reservation management codes (customer self-service without a phone lookup).
-- The code itself is never stored in clear: manage_code_hash (keyed HMAC) is used for lookup,
-- manage_code_sealed (AES-GCM) lets the signed-in owner see it again in the app.
-- reference is a short non-secret label for conversations with staff ("R-7KQ4M2").

ALTER TABLE reservations ADD COLUMN reference VARCHAR(12);
ALTER TABLE reservations ADD COLUMN manage_code_hash VARCHAR(64);
ALTER TABLE reservations ADD COLUMN manage_code_sealed VARCHAR(200);
ALTER TABLE reservations ADD COLUMN cancelled_at TIMESTAMPTZ;
ALTER TABLE reservations ADD COLUMN cancel_reason VARCHAR(500);
ALTER TABLE reservations ADD COLUMN cancelled_via VARCHAR(20);

-- Existing reservations get a reference derived from their id; they have no code until staff reissue one.
UPDATE reservations SET reference = 'R-' || upper(substr(replace(id::text, '-', ''), 1, 8)) WHERE reference IS NULL;
ALTER TABLE reservations ALTER COLUMN reference SET NOT NULL;

CREATE UNIQUE INDEX ux_reservations_reference ON reservations (reference);
CREATE UNIQUE INDEX ux_reservations_manage_code_hash ON reservations (manage_code_hash) WHERE manage_code_hash IS NOT NULL;
CREATE INDEX idx_reservations_table_time ON reservations (table_id, reserved_at);
