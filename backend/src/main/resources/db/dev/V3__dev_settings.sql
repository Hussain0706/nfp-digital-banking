-- Dev-only configuration overrides (only runs when SPRING_PROFILES_ACTIVE=dev).
-- Lowers beneficiary cooling period in dev only so manual testing does not wait 24 hours.
UPDATE system_settings
SET setting_value = '2',
    description = 'Dev-only: 2-minute cooling period before a newly added beneficiary becomes ACTIVE'
WHERE setting_key = 'BENEFICIARY_COOLING_MINUTES';
