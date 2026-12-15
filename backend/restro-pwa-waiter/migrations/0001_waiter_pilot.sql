-- Acropin Restro Waiter Pilot D1 Schema (Production)
-- Authoritative tenant-isolated tables using exact integer paise pricing.

CREATE TABLE IF NOT EXISTS restaurants (
    id TEXT PRIMARY KEY,
    slug TEXT NOT NULL UNIQUE,
    name TEXT NOT NULL,
    gst_enabled INTEGER NOT NULL DEFAULT 1,
    service_charge_enabled INTEGER NOT NULL DEFAULT 0,
    service_charge_bps INTEGER NOT NULL DEFAULT 0,
    checkout_approval_enabled INTEGER NOT NULL DEFAULT 1,
    updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS staff_users (
    id TEXT PRIMARY KEY,
    google_sub TEXT NOT NULL UNIQUE,
    email TEXT NOT NULL,
    display_name TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS staff_memberships (
    id TEXT PRIMARY KEY,
    restaurant_id TEXT NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    user_id TEXT NOT NULL REFERENCES staff_users(id) ON DELETE CASCADE,
    role TEXT NOT NULL CHECK (role IN ('owner', 'manager', 'waiter', 'kitchen')),
    permissions_json TEXT NOT NULL DEFAULT '[]',
    status TEXT NOT NULL CHECK (status IN ('ACTIVE', 'REVOKED', 'SUSPENDED')) DEFAULT 'ACTIVE',
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    UNIQUE(restaurant_id, user_id)
);

CREATE TABLE IF NOT EXISTS staff_sessions (
    token_hash TEXT PRIMARY KEY,
    user_id TEXT NOT NULL REFERENCES staff_users(id) ON DELETE CASCADE,
    email TEXT NOT NULL,
    display_name TEXT NOT NULL,
    expires_at INTEGER NOT NULL,
    revoked_at INTEGER,
    created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS staff_invites (
    token_hash TEXT PRIMARY KEY,
    restaurant_id TEXT NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    role TEXT NOT NULL CHECK (role IN ('owner', 'manager', 'waiter', 'kitchen')),
    invited_email TEXT,
    permissions_json TEXT NOT NULL DEFAULT '[]',
    created_by TEXT NOT NULL,
    expires_at INTEGER NOT NULL,
    used_at INTEGER,
    used_by_user_id TEXT,
    revoked_at INTEGER,
    created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS staff_device_keys (
    device_key_id TEXT NOT NULL,
    restaurant_id TEXT NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    user_id TEXT NOT NULL REFERENCES staff_users(id) ON DELETE CASCADE,
    public_key_base64 TEXT NOT NULL,
    algorithm TEXT NOT NULL DEFAULT 'EC_P256_SHA256',
    revoked_at INTEGER,
    created_at INTEGER NOT NULL,
    last_seen_at INTEGER NOT NULL,
    PRIMARY KEY (device_key_id, restaurant_id, user_id)
);

CREATE TABLE IF NOT EXISTS restaurant_tables (
    restaurant_id TEXT NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    table_id TEXT NOT NULL,
    table_number INTEGER NOT NULL,
    section TEXT NOT NULL DEFAULT 'Indoor',
    capacity INTEGER NOT NULL DEFAULT 4,
    shape TEXT NOT NULL DEFAULT 'ROUND',
    x_pos REAL NOT NULL DEFAULT 0.2,
    y_pos REAL NOT NULL DEFAULT 0.2,
    status TEXT NOT NULL DEFAULT 'EMPTY',
    guest_count INTEGER NOT NULL DEFAULT 0,
    assigned_waiter_id TEXT,
    assigned_waiter_name TEXT,
    active_menu_token TEXT NOT NULL,
    menu_path TEXT NOT NULL,
    seated_at_ms INTEGER,
    updated_at_ms INTEGER NOT NULL,
    PRIMARY KEY (restaurant_id, table_id)
);

CREATE TABLE IF NOT EXISTS menu_items (
    restaurant_id TEXT NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    item_id TEXT NOT NULL,
    name TEXT NOT NULL,
    category TEXT NOT NULL,
    station TEXT NOT NULL,
    price_paise INTEGER NOT NULL CHECK (price_paise >= 0),
    gst_bps INTEGER NOT NULL DEFAULT 500 CHECK (gst_bps >= 0),
    is_veg INTEGER NOT NULL DEFAULT 1,
    is_jain INTEGER NOT NULL DEFAULT 0,
    is_favorite INTEGER NOT NULL DEFAULT 0,
    is_sold_out INTEGER NOT NULL DEFAULT 0,
    remaining_qty INTEGER,
    return_at_label TEXT,
    prep_minutes INTEGER NOT NULL DEFAULT 12,
    updated_at_ms INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (restaurant_id, item_id)
);

CREATE TABLE IF NOT EXISTS menu_modifiers (
    restaurant_id TEXT NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    modifier_id TEXT NOT NULL,
    name TEXT NOT NULL,
    price_paise INTEGER NOT NULL DEFAULT 0 CHECK (price_paise >= 0),
    is_sold_out INTEGER NOT NULL DEFAULT 0,
    group_name TEXT NOT NULL DEFAULT 'Add-ons',
    PRIMARY KEY (restaurant_id, modifier_id)
);

CREATE TABLE IF NOT EXISTS order_lines (
    restaurant_id TEXT NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    line_id TEXT NOT NULL,
    table_id TEXT NOT NULL,
    menu_item_id TEXT NOT NULL,
    item_name TEXT NOT NULL,
    station TEXT NOT NULL,
    course TEXT NOT NULL,
    seat_number INTEGER NOT NULL DEFAULT 1,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    unit_price_paise INTEGER NOT NULL CHECK (unit_price_paise >= 0),
    gst_bps INTEGER NOT NULL DEFAULT 500 CHECK (gst_bps >= 0),
    modifiers_json TEXT NOT NULL DEFAULT '[]',
    notes TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL CHECK (status IN ('HELD', 'RECEIVED', 'COOKING', 'READY', 'SERVED', 'CANCELLED')),
    created_at_ms INTEGER NOT NULL,
    fired_at_ms INTEGER,
    ready_at_ms INTEGER,
    served_at_ms INTEGER,
    cancelled_by TEXT,
    cancel_reason TEXT,
    PRIMARY KEY (restaurant_id, line_id)
);

CREATE TABLE IF NOT EXISTS cancellation_logs (
    restaurant_id TEXT NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    log_id TEXT NOT NULL,
    table_id TEXT NOT NULL,
    item_name TEXT NOT NULL,
    quantity INTEGER NOT NULL,
    wastage_cost_paise INTEGER NOT NULL DEFAULT 0,
    reason TEXT NOT NULL,
    approved_by TEXT NOT NULL,
    cancelled_at_ms INTEGER NOT NULL,
    PRIMARY KEY (restaurant_id, log_id)
);

CREATE TABLE IF NOT EXISTS qr_orders (
    restaurant_id TEXT NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    qr_order_id TEXT NOT NULL,
    table_id TEXT NOT NULL,
    guest_label TEXT NOT NULL,
    items_summary TEXT NOT NULL,
    items_json TEXT NOT NULL DEFAULT '[]',
    total_amount_paise INTEGER NOT NULL CHECK (total_amount_paise >= 0),
    notes TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED')) DEFAULT 'PENDING',
    received_at_ms INTEGER NOT NULL,
    PRIMARY KEY (restaurant_id, qr_order_id)
);

CREATE TABLE IF NOT EXISTS service_alerts (
    restaurant_id TEXT NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    alert_id TEXT NOT NULL,
    table_id TEXT NOT NULL,
    type TEXT NOT NULL,
    message TEXT NOT NULL,
    assigned_waiter_name TEXT,
    escalated_to TEXT,
    is_acknowledged INTEGER NOT NULL DEFAULT 0,
    is_resolved INTEGER NOT NULL DEFAULT 0,
    created_at_ms INTEGER NOT NULL,
    PRIMARY KEY (restaurant_id, alert_id)
);

CREATE TABLE IF NOT EXISTS bill_settlements (
    restaurant_id TEXT NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    settlement_id TEXT NOT NULL,
    table_id TEXT NOT NULL,
    split_mode TEXT NOT NULL,
    split_parts_json TEXT NOT NULL,
    subtotal_paise INTEGER NOT NULL,
    gst_paise INTEGER NOT NULL,
    service_charge_paise INTEGER NOT NULL DEFAULT 0,
    voluntary_tip_paise INTEGER NOT NULL DEFAULT 0,
    total_paid_paise INTEGER NOT NULL,
    payment_method TEXT NOT NULL,
    settled_by_user_id TEXT NOT NULL,
    settled_at_ms INTEGER NOT NULL,
    PRIMARY KEY (restaurant_id, settlement_id)
);

CREATE TABLE IF NOT EXISTS checkout_approval_redemptions (
    restaurant_id TEXT NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    jti TEXT NOT NULL,
    table_id TEXT NOT NULL,
    waiter_id TEXT NOT NULL,
    device_key_id TEXT NOT NULL,
    iat_ms INTEGER NOT NULL,
    exp_ms INTEGER NOT NULL,
    redeemed_at_ms INTEGER NOT NULL,
    PRIMARY KEY (restaurant_id, jti)
);

CREATE TABLE IF NOT EXISTS idempotency_records (
    scope_key TEXT NOT NULL,
    idempotency_key TEXT NOT NULL,
    request_hash TEXT NOT NULL,
    status_code INTEGER NOT NULL,
    response_json TEXT NOT NULL,
    created_at_ms INTEGER NOT NULL,
    PRIMARY KEY (scope_key, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_memberships_user ON staff_memberships(user_id, status);
CREATE INDEX IF NOT EXISTS idx_tables_token ON restaurant_tables(restaurant_id, active_menu_token);
CREATE INDEX IF NOT EXISTS idx_orders_table_status ON order_lines(restaurant_id, table_id, status);
CREATE INDEX IF NOT EXISTS idx_qr_orders_status ON qr_orders(restaurant_id, status, received_at_ms);
CREATE INDEX IF NOT EXISTS idx_alerts_resolved ON service_alerts(restaurant_id, is_resolved, created_at_ms);
CREATE INDEX IF NOT EXISTS idx_settlements_time ON bill_settlements(restaurant_id, settled_at_ms);
