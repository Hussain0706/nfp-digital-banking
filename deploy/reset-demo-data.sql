-- NFP Digital Banking: Non-production demo data reset script
-- Preserves Flyway schema history, reference roles, system settlement accounts, and default system settings.
-- NEVER run on real user data in production.

SET FOREIGN_KEY_CHECKS = 0;

TRUNCATE TABLE idempotency_records;
TRUNCATE TABLE audit_logs;
TRUNCATE TABLE notifications;
TRUNCATE TABLE notification_preferences;
TRUNCATE TABLE ledger_entries;
TRUNCATE TABLE transactions;
TRUNCATE TABLE scheduled_transfers;
TRUNCATE TABLE fixed_deposits;
TRUNCATE TABLE virtual_cards;
TRUNCATE TABLE savings_goals;
TRUNCATE TABLE support_ticket_messages;
TRUNCATE TABLE support_tickets;
TRUNCATE TABLE account_unfreeze_requests;
TRUNCATE TABLE account_status_history;
TRUNCATE TABLE beneficiaries;
TRUNCATE TABLE kyc_documents;
TRUNCATE TABLE otp_tokens;
TRUNCATE TABLE refresh_tokens;
TRUNCATE TABLE user_roles;
TRUNCATE TABLE customer_profiles;

DELETE FROM accounts WHERE system_account_code IS NULL;
UPDATE accounts SET balance = 0.00 WHERE system_account_code IS NOT NULL;
DELETE FROM users;

SET FOREIGN_KEY_CHECKS = 1;
