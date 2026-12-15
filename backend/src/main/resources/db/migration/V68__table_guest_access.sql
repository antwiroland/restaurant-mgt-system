-- Access to an occupied table's orders from its QR code. A guest proves they belong to the table's current sitting by
-- entering the phone number on its orders; the server then issues a short-lived access token. Only a hash of the token
-- and of the verified phone are stored.
CREATE TABLE table_guest_access (
    id UUID PRIMARY KEY,
    table_id UUID NOT NULL REFERENCES restaurant_tables(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    phone_hash VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ NOT NULL,
    last_used_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ
);
CREATE INDEX idx_table_guest_access_table ON table_guest_access (table_id, expires_at);
