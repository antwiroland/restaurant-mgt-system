-- First-administrator bootstrap. One row (id = 1) records whether initial setup has been done; the setup endpoint locks it
-- (SELECT ... FOR UPDATE) so two concurrent requests cannot both create a first administrator.
CREATE TABLE system_setup (
    id INT PRIMARY KEY CHECK (id = 1),
    completed_at TIMESTAMPTZ,
    completed_by UUID REFERENCES users(id) ON DELETE SET NULL,
    recovery_count INT NOT NULL DEFAULT 0,
    last_recovered_at TIMESTAMPTZ
);

-- Existing installations already have an administrator (promoted by hand): mark their setup as done.
INSERT INTO system_setup (id, completed_at, completed_by)
SELECT 1,
       CASE WHEN EXISTS (SELECT 1 FROM users WHERE role = 'ADMIN') THEN NOW() END,
       (SELECT id FROM users WHERE role = 'ADMIN' ORDER BY created_at LIMIT 1);
