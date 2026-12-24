# Architecture, Diagrams & Decision Records

## 1. End-to-End Workflows

1. **Customer Journey (Onboarding to Transfer):**
   Register (`/api/v1/auth/register`) -> Verify email OTP via Mailpit (`/verify-email`) -> Login (`/login`) receiving in-memory JWT + `HttpOnly` refresh cookie -> Submit KYC identity details (`/kyc/submit`) -> Set 4-digit transaction PIN -> Once Employee approves KYC, Savings Account activates (`ACTIVE`, ₹1,000 minimum balance) -> Fund via Demo Cash Desk (`dev`) or incoming transfer -> Add beneficiary (30-minute security cooling period) -> Execute idempotent P2P transfer with transaction PIN -> Download OpenPDF statement or receipt.
2. **Employee Operations Workflow:**
   Review pending KYC queue (`GET /api/v1/employee/kyc/pending`) -> Approve/reject KYC (`POST /decision`) -> Lookup customers -> Freeze compromised accounts (`POST /freeze`) -> Initiate unfreeze requests (`POST /unfreeze-requests`, maker) -> Handle customer support ticket threads.
3. **Admin Governance & Monitoring Workflow:**
   Monitor platform transaction volume & download CSV reports (`GET /api/v1/admin/reports/summary`) -> Approve/reject unfreeze requests (`POST /api/v1/admin/unfreeze-requests/{id}/decision`, checker) -> Configure global settings or per-customer daily/single-tx limits -> Run automated ledger reconciliation (`GET /api/v1/admin/reconciliation`) -> Audit immutable security logs (`GET /api/v1/admin/audit-logs`).

---

## 2. Internal P2P Transfer Sequence Diagram

```mermaid
sequenceDiagram
    autonumber
    actor Customer
    participant API as TransferController
    participant Svc as TransferService
    participant Tx as TransferTxProcessor
    participant Fraud as FraudDetectionService
    participant DB as MySQL (InnoDB)
    participant Bus as Spring Event Bus (AFTER_COMMIT)

    Customer->>API: POST /api/v1/transfers (Idempotency-Key, PIN, payload)
    API->>Svc: initiateTransfer(userId, idempotencyKey, request)
    Svc->>Tx: executeInTransaction()
    Tx->>DB: Check IdempotencyRecord (userId, key)
    alt Key already exists with matching hash
        DB-->>Tx: Cached response payload
        Tx-->>Customer: 200 OK (single debit preserved)
    else Key exists with different payload hash
        Tx-->>Customer: 409 IDEMPOTENCY_CONFLICT
    else New idempotency key
        Tx->>DB: Validate active sender & recipient accounts + PIN + active beneficiary
        Tx->>Tx: Enforce system & per-customer daily/single limits
        Tx->>Fraud: Evaluate anomaly, new-beneficiary, velocity & recent PIN change rules
        alt FRAUD_HOLD_ENABLED=true and risk rule triggered
            Tx->>DB: Persist FAILED transfer audit + return 422 FRAUD_HOLD_TRIGGERED
        else Proceed to settlement
            Tx->>DB: SELECT ... FOR UPDATE accounts ORDER BY id ASC (prevents deadlock)
            Tx->>Tx: Verify (balance - amount) >= minimumBalance (1000.00)
            Tx->>DB: Debit source, credit destination, insert balanced DEBIT & CREDIT ledger_entries
            Tx->>DB: Save IdempotencyRecord + AuditLog + TransactionCompletedEvent
            DB-->>Tx: COMMIT
            Tx->>Bus: Publish TransactionCompletedEvent AFTER_COMMIT
            Bus-->>Customer: Async Email (Mailpit) + In-app Notification
            Tx-->>Customer: 201 Created (TransferResponse + reference)
        end
    end
```

---

## 3. Database Entity-Relationship Diagram (Flyway `V1`–`V7`)

```mermaid
erDiagram
    USERS ||--o{ USER_ROLES : has
    ROLES ||--o{ USER_ROLES : assigned
    USERS ||--o| CUSTOMER_PROFILES : owns
    USERS ||--o{ REFRESH_TOKENS : holds
    USERS ||--o{ OTP_TOKENS : receives
    USERS ||--o{ ACCOUNTS : owns
    ACCOUNTS ||--o{ ACCOUNT_STATUS_HISTORY : logs
    ACCOUNTS ||--o{ ACCOUNT_UNFREEZE_REQUESTS : requests
    USERS ||--o{ KYC_DOCUMENTS : uploads
    USERS ||--o{ BENEFICIARIES : saves
    ACCOUNTS ||--o{ TRANSACTIONS : originates_or_receives
    TRANSACTIONS ||--o{ LEDGER_ENTRIES : posts
    ACCOUNTS ||--o{ LEDGER_ENTRIES : records
    USERS ||--o{ IDEMPOTENCY_RECORDS : caches
    USERS ||--o{ SCHEDULED_TRANSFERS : schedules
    ACCOUNTS ||--o{ FIXED_DEPOSITS : funds
    ACCOUNTS ||--o{ VIRTUAL_CARDS : backs
    ACCOUNTS ||--o{ SAVINGS_GOALS : funds
    USERS ||--o{ SUPPORT_TICKETS : raises
    SUPPORT_TICKETS ||--o{ SUPPORT_TICKET_MESSAGES : contains
    USERS ||--o{ NOTIFICATIONS : receives
    USERS ||--o{ NOTIFICATION_PREFERENCES : configures
    USERS ||--o{ AUDIT_LOGS : audited_for
```

---

## 4. Architecture Decision Records (ADRs)

### ADR-001: Double-Entry Ledger Alongside Materialized Account Balance
- **Context:** Simple `UPDATE accounts SET balance = balance - ?` leaves no mathematical proof against silent drift or partial failures.
- **Decision:** Every financial movement posts balanced `DEBIT` and `CREDIT` rows to `ledger_entries` (referencing `transactions`) inside the same `@Transactional` unit that updates `accounts.balance`, backed by system settlement pools (`CASH_DESK_IN`, `CASH_DESK_OUT`, `FD_PRINCIPAL_POOL`, `SAVINGS_GOAL_POOL`).
- **Consequence:** `/api/v1/admin/reconciliation` mathematically proves `SUM(debits) == SUM(credits)` and `account.balance == ledger net` across all accounts at any time.

### ADR-002: Pessimistic Write Locks Ordered Ascending by Account Primary Key
- **Context:** Concurrent transfers (`A -> B` and `B -> A`) or bursts (`50` parallel transfers out of `A`) can cause MySQL deadlocks or lost balance updates.
- **Decision:** `TransferTxProcessor` acquires `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) locks ordered strictly ascending by `account.id` (`findAllByIdInForUpdateOrdered`), preventing circular lock waits.
- **Consequence:** Under 40+40 bidirectional stress tests and 50-thread minimum-balance race tests, zero deadlocks occur and minimum balance (`₹1,000.00`) is never violated.

### ADR-003: In-Memory Access JWT + Rotating HttpOnly Refresh Cookie + CSRF Header
- **Context:** Storing JWTs in `localStorage` exposes credentials to XSS; storing refresh tokens purely stateless prevents immediate revocation.
- **Decision:** Access JWT (short TTL) lives in JS memory only (`client.ts`). Refresh tokens live in `refresh_tokens` (SHA-256 hashed) and travel via `HttpOnly; SameSite=Lax` cookie, rotated on every `/refresh` call with reuse detection that revokes the entire token family, paired with `X-Requested-With: MeridianBank` on cookie endpoints.
- **Consequence:** Password changes, lockouts, and explicit logouts invalidate sessions immediately across devices.

### ADR-004: UTC Storage Everywhere with Explicit `Asia/Kolkata` (`IST`) Formatting
- **Context:** Server timezone drift shifts SQL `DATE` columns (FD maturity dates, statement windows) by +/- 1 day across environments.
- **Decision:** `MeridianBankApplication` forces `TimeZone.setDefault("UTC")`, Surefire and Docker set `-Duser.timezone=UTC`, JDBC enforces `serverTimezone=UTC`, MySQL runs `--default-time-zone=+00:00`, and UI/OpenPDF convert timestamps to `IST` exclusively at presentation boundaries.

### ADR-005: Non-Blocking Event Notifications via `AFTER_COMMIT` + Resilience Fallback
- **Context:** Sending SMTP mail synchronously inside a financial transaction risks rolling back a valid ledger transfer if Mailpit/SMTP stalls, or emailing customers about rolled-back debits.
- **Decision:** Email and in-app notification listeners bind via `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` + `@Async("bankAsyncExecutor")` and degrade gracefully on mail transport warnings.
