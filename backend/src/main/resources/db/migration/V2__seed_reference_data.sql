-- Meridian Trust Bank: Mandatory reference roles, system settlement accounts, and default rules

INSERT INTO roles (name) VALUES
    ('CUSTOMER'),
    ('EMPLOYEE'),
    ('ADMIN');

-- System clearing accounts used to keep double-entry ledger balanced for deposits, withdrawals, fees, and interest.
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
) VALUES
    (
        '00000000-0000-4000-8000-000000000001',
        NULL,
        '000100000001',
        'MTBK0000001',
        'Meridian Central Treasury',
        'SYSTEM',
        'CASH_SETTLEMENT',
        'ACTIVE',
        0.00,
        0.00,
        0,
        CURRENT_TIMESTAMP(6)
    ),
    (
        '00000000-0000-4000-8000-000000000002',
        NULL,
        '000100000002',
        'MTBK0000001',
        'Meridian Central Treasury',
        'SYSTEM',
        'FEE_INCOME',
        'ACTIVE',
        0.00,
        0.00,
        0,
        CURRENT_TIMESTAMP(6)
    ),
    (
        '00000000-0000-4000-8000-000000000003',
        NULL,
        '000100000003',
        'MTBK0000001',
        'Meridian Central Treasury',
        'SYSTEM',
        'INTEREST_EXPENSE',
        'ACTIVE',
        0.00,
        0.00,
        0,
        CURRENT_TIMESTAMP(6)
    );

INSERT INTO system_settings (setting_key, setting_value, description) VALUES
    ('DEFAULT_MINIMUM_BALANCE', '1000.00', 'Minimum required balance for savings accounts in INR'),
    ('DEFAULT_PER_TRANSFER_LIMIT', '100000.00', 'Maximum single transfer amount in INR'),
    ('DEFAULT_DAILY_LIMIT', '200000.00', 'Maximum cumulative daily debit transfers in INR'),
    ('DEFAULT_MONTHLY_LIMIT', '1000000.00', 'Maximum cumulative monthly debit transfers in INR'),
    ('BENEFICIARY_COOLING_MINUTES', '30', 'Cooling period before a newly added beneficiary becomes ACTIVE'),
    ('PIN_MAX_FAILED_ATTEMPTS', '3', 'Wrong transaction PIN attempts allowed before locking PIN'),
    ('BLOCK_CREDITS_ON_FROZEN_ACCOUNT', 'false', 'Whether FROZEN accounts also reject incoming credit transfers'),
    ('FRAUD_HOLD_ENABLED', 'false', 'Whether simulated fraud alerts place a hold on transfers');
