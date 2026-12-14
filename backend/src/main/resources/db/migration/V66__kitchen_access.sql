-- Kitchen permissions granted to individual staff accounts on top of their role (CHEF holds them all by role).
-- users.role is a plain VARCHAR, so the new CHEF role needs no schema change.
CREATE TABLE kitchen_user_permissions (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    permission VARCHAR(50) NOT NULL,
    granted_by UUID REFERENCES users(id) ON DELETE SET NULL,
    granted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, permission)
);
