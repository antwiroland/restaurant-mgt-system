-- Centralised admin settings. Operational configuration moves out of environment properties into typed tables edited
-- from Settings in the admin dashboard. No rows are inserted here: on first start the application imports the values
-- the deployment was running with (environment variables / application properties) and records that import in the
-- audit log, so nothing a restaurant had configured is lost.
--
-- Single-row tables (id = 1) hold organisation-wide sections. settings_orders and settings_tables also allow one row
-- per branch: a branch row's NULL columns inherit the organisation row (branch value wins when set).
-- Secret columns hold values encrypted by the application (enc:v1:...); they are never returned by the API.

CREATE TABLE settings_mail (
    id INT PRIMARY KEY CHECK (id = 1),
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    host VARCHAR(255),
    port INT NOT NULL DEFAULT 587 CHECK (port BETWEEN 1 AND 65535),
    username VARCHAR(255),
    password VARCHAR(2048),
    auth BOOLEAN NOT NULL DEFAULT TRUE,
    security VARCHAR(10) NOT NULL DEFAULT 'STARTTLS' CHECK (security IN ('NONE', 'STARTTLS', 'SSL')),
    from_address VARCHAR(255) NOT NULL,
    from_name VARCHAR(120),
    reply_to VARCHAR(255),
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL
);

CREATE TABLE settings_payments (
    id INT PRIMARY KEY CHECK (id = 1),
    gateway VARCHAR(20) NOT NULL DEFAULT 'SIMULATED' CHECK (gateway IN ('SIMULATED', 'PAYSTACK')),
    paystack_environment VARCHAR(10) NOT NULL DEFAULT 'TEST' CHECK (paystack_environment IN ('TEST', 'LIVE')),
    paystack_public_key VARCHAR(255),
    paystack_secret_key VARCHAR(2048),
    callback_url VARCHAR(500),
    cash_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    mobile_money_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    card_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    online_channels VARCHAR(120) NOT NULL DEFAULT 'mobile_money,card',
    require_open_shift_for_cash BOOLEAN NOT NULL DEFAULT TRUE,
    pending_check_after_minutes INT NOT NULL DEFAULT 15 CHECK (pending_check_after_minutes BETWEEN 1 AND 1440),
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL
);

CREATE TABLE settings_orders (
    id UUID PRIMARY KEY,
    branch_id UUID REFERENCES branches(id) ON DELETE CASCADE,
    accepting_online_orders BOOLEAN,
    paused_message VARCHAR(300),
    pickup_enabled BOOLEAN,
    delivery_enabled BOOLEAN,
    minimum_order_amount NUMERIC(12, 2) CHECK (minimum_order_amount >= 0),
    customer_can_cancel_pending BOOLEAN,
    unpaid_pickup_expiry_minutes INT CHECK (unpaid_pickup_expiry_minutes BETWEEN 5 AND 1440),
    group_order_idle_expiry_hours INT CHECK (group_order_idle_expiry_hours BETWEEN 1 AND 168),
    feedback_window_days INT CHECK (feedback_window_days BETWEEN 1 AND 90),
    default_branch_id UUID REFERENCES branches(id) ON DELETE SET NULL,
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL
);
CREATE UNIQUE INDEX ux_settings_orders_org ON settings_orders ((1)) WHERE branch_id IS NULL;
CREATE UNIQUE INDEX ux_settings_orders_branch ON settings_orders (branch_id) WHERE branch_id IS NOT NULL;

CREATE TABLE settings_tables (
    id UUID PRIMARY KEY,
    branch_id UUID REFERENCES branches(id) ON DELETE CASCADE,
    qr_ordering_enabled BOOLEAN,
    online_reservations_enabled BOOLEAN,
    reservation_hold_before_minutes INT CHECK (reservation_hold_before_minutes BETWEEN 0 AND 720),
    reservation_no_show_after_minutes INT CHECK (reservation_no_show_after_minutes BETWEEN 5 AND 720),
    served_unpaid_alert_minutes INT CHECK (served_unpaid_alert_minutes BETWEEN 1 AND 600),
    bill_waiting_alert_minutes INT CHECK (bill_waiting_alert_minutes BETWEEN 1 AND 600),
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL
);
CREATE UNIQUE INDEX ux_settings_tables_org ON settings_tables ((1)) WHERE branch_id IS NULL;
CREATE UNIQUE INDEX ux_settings_tables_branch ON settings_tables (branch_id) WHERE branch_id IS NOT NULL;

CREATE TABLE settings_loyalty (
    id INT PRIMARY KEY CHECK (id = 1),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    points_per_unit INT NOT NULL DEFAULT 1 CHECK (points_per_unit BETWEEN 0 AND 1000),
    point_value NUMERIC(10, 4) NOT NULL DEFAULT 0.01 CHECK (point_value > 0),
    min_redeem_points INT NOT NULL DEFAULT 0 CHECK (min_redeem_points >= 0),
    max_redeem_percent INT NOT NULL DEFAULT 50 CHECK (max_redeem_percent BETWEEN 0 AND 100),
    eligible_order_types VARCHAR(60) NOT NULL DEFAULT 'PICKUP,DELIVERY,DINE_IN',
    notify_on_earn BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL
);

CREATE TABLE settings_hr (
    id INT PRIMARY KEY CHECK (id = 1),
    clock_pin_max_attempts INT NOT NULL DEFAULT 5 CHECK (clock_pin_max_attempts BETWEEN 3 AND 20),
    clock_pin_lockout_minutes INT NOT NULL DEFAULT 15 CHECK (clock_pin_lockout_minutes BETWEEN 1 AND 1440),
    leave_non_working_days VARCHAR(30) NOT NULL DEFAULT 'SAT,SUN',
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL
);

CREATE TABLE settings_inventory (
    id INT PRIMARY KEY CHECK (id = 1),
    block_when_insufficient BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL
);

CREATE TABLE settings_email (
    id INT PRIMARY KEY CHECK (id = 1),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    staff_copy_address VARCHAR(255),
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL
);

-- One row per customised template; a missing row means the built-in default text is used.
CREATE TABLE settings_email_templates (
    template_type VARCHAR(40) PRIMARY KEY,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    subject VARCHAR(200) NOT NULL,
    body TEXT NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL
);

CREATE TABLE settings_notifications (
    id INT PRIMARY KEY CHECK (id = 1),
    push_provider VARCHAR(10) NOT NULL DEFAULT 'LOG' CHECK (push_provider IN ('LOG', 'EXPO')),
    expo_access_token VARCHAR(2048),
    sms_provider VARCHAR(10) NOT NULL DEFAULT 'LOG' CHECK (sms_provider IN ('LOG', 'HUBTEL', 'ARKESEL')),
    sms_sender_id VARCHAR(11) NOT NULL DEFAULT 'RestoMgr',
    hubtel_client_id VARCHAR(255),
    hubtel_client_secret VARCHAR(2048),
    arkesel_api_key VARCHAR(2048),
    whatsapp_provider VARCHAR(10) NOT NULL DEFAULT 'LOG' CHECK (whatsapp_provider IN ('LOG', 'META')),
    whatsapp_access_token VARCHAR(2048),
    whatsapp_phone_number_id VARCHAR(64),
    whatsapp_template_name VARCHAR(120),
    whatsapp_template_language VARCHAR(10) NOT NULL DEFAULT 'en',
    default_country_code VARCHAR(4) NOT NULL DEFAULT '233',
    orders_push BOOLEAN NOT NULL DEFAULT TRUE,
    reservations_push BOOLEAN NOT NULL DEFAULT TRUE,
    reservation_messages BOOLEAN NOT NULL DEFAULT TRUE,
    payments_push BOOLEAN NOT NULL DEFAULT TRUE,
    inventory_alerts BOOLEAN NOT NULL DEFAULT TRUE,
    hr_push BOOLEAN NOT NULL DEFAULT TRUE,
    payroll_push BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL
);

CREATE TABLE settings_payroll (
    id INT PRIMARY KEY CHECK (id = 1),
    disbursement_provider VARCHAR(10) NOT NULL DEFAULT 'NONE' CHECK (disbursement_provider IN ('NONE', 'PAYSTACK')),
    payout_check_after_minutes INT NOT NULL DEFAULT 5 CHECK (payout_check_after_minutes BETWEEN 1 AND 1440),
    notify_payslips BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL
);

-- Who may view or change each Settings section, beyond the built-in rules (administrators: everything; see
-- SettingsAccessService). permission is "settings.<section>.view" or "settings.<section>.manage".
CREATE TABLE settings_user_permissions (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    permission VARCHAR(60) NOT NULL,
    granted_by UUID REFERENCES users(id) ON DELETE SET NULL,
    granted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, permission)
);
