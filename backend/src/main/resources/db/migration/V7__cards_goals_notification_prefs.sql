INSERT INTO accounts (
    public_id,
    user_id,
    account_number,
    ifsc_code,
    branch_name,
    account_type,
    system_account_code,
    status,
    balance,
    minimum_balance,
    version,
    opened_at
) VALUES (
    '00000000-0000-4000-8000-000000000005',
    NULL,
    '000100000005',
    'MTBK0000001',
    'Meridian Central Treasury',
    'SYSTEM',
    'SAVINGS_GOAL_POOL',
    'ACTIVE',
    0.00,
    0.00,
    0,
    CURRENT_TIMESTAMP(6)
);

CREATE TABLE virtual_cards (
    id BIGINT NOT NULL AUTO_INCREMENT,
    public_id CHAR(36) NOT NULL,
    user_id BIGINT NOT NULL,
    account_id BIGINT NOT NULL,
    card_label VARCHAR(80) NOT NULL,
    card_number_masked VARCHAR(24) NOT NULL,
    last_four CHAR(4) NOT NULL,
    expiry_month INT NOT NULL,
    expiry_year INT NOT NULL,
    network VARCHAR(16) NOT NULL DEFAULT 'VISA',
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    daily_limit DECIMAL(19, 2) NOT NULL DEFAULT 25000.00,
    online_payments_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    contactless_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    international_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_virtual_cards_public_id (public_id),
    INDEX idx_virtual_cards_user (user_id, created_at),
    CONSTRAINT fk_cards_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_cards_account FOREIGN KEY (account_id) REFERENCES accounts (id) ON DELETE RESTRICT,
    CONSTRAINT chk_cards_daily_limit CHECK (daily_limit >= 1000.00 AND daily_limit <= 200000.00)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE savings_goals (
    id BIGINT NOT NULL AUTO_INCREMENT,
    public_id CHAR(36) NOT NULL,
    user_id BIGINT NOT NULL,
    source_account_id BIGINT NOT NULL,
    name VARCHAR(80) NOT NULL,
    target_amount DECIMAL(19, 2) NOT NULL,
    current_amount DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    target_date DATE NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    completed_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_savings_goals_public_id (public_id),
    INDEX idx_savings_goals_user (user_id, created_at),
    CONSTRAINT fk_goals_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_goals_account FOREIGN KEY (source_account_id) REFERENCES accounts (id) ON DELETE RESTRICT,
    CONSTRAINT chk_goals_target CHECK (target_amount >= 500.00),
    CONSTRAINT chk_goals_current CHECK (current_amount >= 0.00)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE notification_preferences (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    event_type VARCHAR(48) NOT NULL,
    in_app_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    email_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_notif_pref_user_event (user_id, event_type),
    CONSTRAINT fk_notif_pref_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
