# NFP Digital Banking — Demo Script & Interview Guide

## Part 1: 5-Minute Live Demo Script

1. **Minute 0:00–1:00 — Architecture, Health & Security Login (`http://localhost:3000` or `5173`):**
   - Show `/actuator/health` returning `{"status":"UP"}` and explain in-memory JWT + `HttpOnly` refresh cookie + RBAC.
   - Sign in as demo customer (`customer@meridianbank.example.com` / `Customer!2026Bank`). Point out masked account number, single-line tabular INR balance, and Indian currency formatting.
2. **Minute 1:00–2:00 — Cash Desk Deposit & Double-Entry Ledger:**
   - Open Cash Desk (`dev` mode) -> Deposit `₹25,000.00`.
   - Open **Transactions** -> Inspect ledger reference (`TXN-...`), click **Receipt PDF** to show the stamped **NFP** letterhead receipt, and open **Statements** to generate a multi-entry PDF statement with exact opening/closing running balances.
3. **Minute 2:00–3:00 — Beneficiaries Cooling Period, Transfers & Mailpit (`http://localhost:8025`):**
   - Add a beneficiary -> Highlight `PENDING` cooling-period countdown -> Execute a P2P transfer with transaction PIN (`4829`) and show Mailpit receiving the async email alert without blocking the API response.
4. **Minute 3:00–4:00 — Phase 2 Wealth & Card Controls:**
   - Create a **Fixed Deposit** (`FD_PRINCIPAL_POOL` ledger entry), freeze/toggle channels on a **Virtual Debit Card**, allocate to a **Savings Goal**, and preview the **Spending Analytics** chart + **Scheduled Transfers**.
5. **Minute 4:00–5:00 — Employee & Admin Governance (`employee@...` / `admin@...`):**
   - Log in as Employee (`employee@meridianbank.example.com`) -> inspect KYC & customer lookup / freeze-unfreeze workflow.
   - Log in as Admin (`admin@meridianbank.example.com`) -> show financial KPIs, per-customer transfer limits override, immutable Audit Logs, and run **Ledger Reconciliation** proving zero ledger imbalance across all accounts.

---

## Part 2: 25 Technical Interview Questions & Grounded Answers

1. **Why use a double-entry ledger table instead of just updating an `accounts.balance` column?**
   An account column gives fast `O(1)` balance reads, while immutable `DEBIT`/`CREDIT` pairs in `ledger_entries` create an auditable invariant (`SUM(DEBIT) == SUM(CREDIT)` for every `COMPLETED` transaction). `ReconciliationService` cross-checks both to detect any discrepancy immediately.
2. **How do you represent money in Java and MySQL?**
   `BigDecimal` with `scale = 2` and `RoundingMode.HALF_EVEN` in Java (`MoneyUtil`), mapped to `DECIMAL(19,2)` in MySQL. Floating-point `double`/`float` is never used.
3. **How did you prevent concurrent transfer deadlocks?**
   `TransferTxProcessor` locks participating accounts using JPA `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) sorted strictly in ascending primary-key (`id`) order via `findAllByIdInForUpdateOrdered`, eliminating circular lock waits.
4. **How does the minimum balance check survive 50 concurrent withdrawals or transfers?**
   The `PESSIMISTIC_WRITE` lock serializes balance checks and updates per account at the database row level, so transaction `T2` reads `T1`'s committed balance rather than a stale snapshot. `TransferIntegrationTest` verifies exact exhaustion with 50 parallel threads.
5. **How does your Idempotency-Key mechanism work?**
   `IdempotencyService` scopes keys by `(user_id, idempotency_key)` and hashes the request payload (`SHA-256`). An identical replay returns the stored JSON response without re-debiting; reusing a key with different payload throws `409 Conflict`.
6. **Why separate `TransferService` from `TransferTxProcessor`?**
   Self-invocation within a Spring `@Service` bypasses the `@Transactional` proxy. Separating the transactional boundary into `TransferTxProcessor` guarantees Spring AOP commits/rolls back properly and ensures `REQUIRES_NEW` or failure-audit recording stays reliable.
7. **Why publish email/notification events using `TransactionPhase.AFTER_COMMIT`?**
   If a transfer transaction rolls back due to an invariant check or DB failure, an eager email would send a false confirmation. `AFTER_COMMIT` ensures alerts fire only for durable transfers, and failures in SMTP do not roll back settled money.
8. **How do you prevent concurrent scheduler instances from double-paying a scheduled transfer?**
   `ScheduledTransferRepository` leases due rows using MySQL 8 `FOR UPDATE SKIP LOCKED` with a short lease lock, so worker instances never execute the same standing instruction simultaneously.
9. **How are JWT access tokens and refresh tokens secured in the frontend and backend?**
   Access tokens remain strictly in React/Axios memory (`inMemoryAccessToken`)—never `localStorage` or `sessionStorage`—while refresh tokens sit in an `HttpOnly; SameSite=Lax` cookie backed by SHA-256 hashes in `refresh_tokens`.
10. **What happens if a stolen refresh token is replayed after rotation?**
    `AuthService` marks rotated tokens as revoked while linking token families (`familyId`). Presenting an already-revoked token triggers family-wide revocation so both legitimate and attacker refresh sessions are invalidated immediately.
11. **If `HttpOnly` cookies are sent automatically by browsers, how do you stop CSRF on `/auth/refresh` and `/auth/logout`?**
    In addition to `SameSite=Lax`, cookie-based endpoints enforce a custom header check (`X-Requested-With: MeridianBank`) that cross-site HTML forms cannot forge, plus strict CORS origin allowlisting.
12. **How do you stop brute-force login and PIN guessing?**
    `AuthService` enforces progressive account lockout after repeated invalid credentials (`5` failures -> timed lock), `SecurityPinService` limits failed PIN attempts, and `RateLimitFilter` applies Bucket4j per-IP/endpoint token buckets.
13. **Why enable `spring.jackson.deserialization.fail-on-unknown-properties: true`?**
    Prevents mass-assignment / parameter-pollution payloads (e.g., injecting `"isAdmin": true` or `"roles": ["ADMIN"]` into DTOs) cleanly at deserialization with `400 Bad Request` (`SecurityAndValidationHardeningIntegrationTest`).
14. **Why force `UTC` in JVM, Surefire, JDBC, and MySQL while showing `IST` in React and PDFs?**
    Mixing local OS timezones (`IST` +05:30) with JDBC shifts SQL `DATE` boundaries across midnight, causing off-by-one-day bugs in fixed-deposit maturity dates and statement filters. All persistence runs in UTC; presentation converts explicitly to `Asia/Kolkata`.
15. **How does the maker-checker unfreeze workflow protect frozen accounts?**
    An `EMPLOYEE` can freeze an account immediately and submit an unfreeze request (`EmployeeOperationsController`), but cannot self-approve unfreezing—an `ADMIN` must approve or reject it via `AdminUnfreezeController`, writing to both `account_status_history` and `audit_logs`.
16. **How are KYC document uploads protected against path traversal and arbitrary execution?**
    `KycStorageService` validates MIME/extensions and file sizes, normalizes storage paths inside an isolated `FILE_UPLOAD_DIR` outside the web root, generates UUID filenames instead of trusting client filenames, and serves bytes only through authorized endpoints.
17. **What are the simulated system settlement accounts and why do they exist?**
    `CASH_DESK_IN`, `CASH_DESK_OUT`, `FD_PRINCIPAL_POOL`, and `SAVINGS_GOAL_POOL` ensure every deposit, withdrawal, FD lock/settlement, and goal contribution still preserves two-sided double-entry accounting without creating orphan credits or debits.
18. **What fraud rules exist and how does `FRAUD_HOLD_ENABLED` affect transfers?**
    `FraudDetectionService` evaluates 5x 90-day average amount anomalies, new beneficiaries above ₹50,000, rapid repeat transfers to the same beneficiary, >10/hr velocity, and a simulated recent PIN/password change risk signal. When `FRAUD_HOLD_ENABLED=true`, triggered transfers fail safely with `422 FRAUD_HOLD_TRIGGERED`.
19. **Why disable `spring.jpa.open-in-view` (`open-in-view: false`)?**
    Keeping Hibernate sessions open during HTTP serialization hides N+1 lazy queries and holds DB connections under slow clients. Disabling OSIV enforces explicit service-layer fetch/projection boundaries before returning DTOs.
20. **How did you avoid JPA N+1 problems on lists and dashboards?**
    Services batch-load related profiles/accounts via `findByUserIdIn(...)` and map lookups cleanly inside read-only service transactions rather than triggering per-row lazy selects.
21. **How does your GlobalExceptionHandler standardize errors without leaking internals?**
    `GlobalExceptionHandler` converts domain (`BankException`), validation, and unexpected exceptions into RFC 9457 `ProblemDetail` payloads containing stable `code` enums and `X-Request-Id` `traceId`, never exposing SQL errors or stack traces.
22. **Why test integration flows with Testcontainers (`mysql:8.4`) instead of H2?**
    H2 differs from MySQL 8.4 InnoDB on `FOR UPDATE SKIP LOCKED`, `CHAR(36)` collations, strict SQL modes, and Flyway DDL execution. Testcontainers verifies the exact production MySQL 8.4 SQL migrations and locking semantics.
23. **How do you enforce code coverage in CI without misleading controller/DTO padding?**
    JaCoCo `0.8.13` checks `>= 80%` instruction and line coverage specifically across `com/meridian/bank/*/service/*.class`, excluding scheduled cron wrappers, inside Maven's `verify` lifecycle (`check-service-coverage`).
24. **How do frontend and backend share an origin in Docker without CORS cookie friction?**
    `frontend/nginx.conf` serves the static React SPA and reverse-proxies `/api/` and `/actuator/health` directly to `http://backend:8080`, while adding `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, and CSP headers.
25. **If deploying this single-instance EC2 architecture for real financial scale, what would change next?**
    Move MySQL to Multi-AZ Amazon RDS, externalize KYC objects to encrypted S3 with KMS, replace single-node Bucket4j with Redis-backed rate limiting, run stateless API instances behind an ALB, and replace simulated cash-desk pools with asynchronous payment-rail clearing webhooks (NEFT/IMPS/UPI).
