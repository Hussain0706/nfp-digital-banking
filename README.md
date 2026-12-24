# NFP Digital Banking System

A full-stack **Digital Banking Management System** built with **Java 21**, **Spring Boot 4.2.0**, **MySQL 8.4 (Flyway)**, and **React 19 + TypeScript + Tailwind CSS + Radix UI**. Engineered around double-entry accounting invariants, pessimistic locking in deterministic ID order, idempotent transfers, rotating HttpOnly refresh tokens, and multi-role RBAC (`CUSTOMER`, `EMPLOYEE`, `ADMIN`).

> **Disclaimer:** Simulated banking application built for engineering demonstration and portfolio verification. No real money or payment rails are connected.

---

## Screenshots

### Customer Overview Dashboard
![NFP Customer Overview Dashboard](docs/screenshots/customer-overview.png)

### Beneficiary Management
![Add New Beneficiary Screen](docs/screenshots/beneficiary-form.png)

### 3-Step Onboarding & Email OTP Verification
| Step 1 — Personal Profile | Step 2 — Email Verification |
| --- | --- |
| ![Registration Step 1](docs/screenshots/register-step1.png) | ![Email OTP Verification](docs/screenshots/register-otp.png) |

### NFP Design System & UI Primitives
![NFP Design Styleguide](docs/screenshots/styleguide-page.png)

---

## System Architecture

```mermaid
flowchart LR
    Browser["Browser (React 19 + TypeScript + Tailwind)"] -->|"HTTPS / REST JSON + HttpOnly Cookie"| Proxy["Nginx Reverse Proxy / Vite Dev"]
    Proxy -->|"/api/v1/* & /actuator/health"| API["Spring Boot 4.2.0 REST Controllers"]
    Proxy -->|"SPA Static Assets"| Static["Built React Bundle (dist/)"]
    API --> Security["Spring Security 7 (JWT Bearer + RBAC + Rate Limit + CSRF Check)"]
    Security --> Services["Service Layer (Ledger, Transfers, Fraud, FD, Cards, Goals, Admin)"]
    Services -->|"JPA / Flyway V1-V7 + Pessimistic Locks"| MySQL[("MySQL 8.4 (UTC / InnoDB)")]
    Services -->|"AFTER_COMMIT Async Events"| Mailpit["SMTP / Mailpit (Port 1025 / UI 8025)"]
    Services -->|"OpenPDF Generation"| PDF["Official PDF Statements & Receipts"]
```

### Core Capabilities

- **Phase 1 Core Banking:** Registration + Email OTP verification, JWT access token (in-memory only) + rotating `HttpOnly` refresh cookie, account lockout & Bucket4j rate limiting, KYC submission & employee review queue, double-entry ledger (`DEBIT` / `CREDIT` per balanced transaction), simulated demo cash desk, beneficiaries with 30-minute security cooling period, idempotent P2P transfers with PIN authorization, searchable transaction history, OpenPDF statements & receipts, and support tickets with employee threads + maker-checker account unfreezing.
- **Phase 2 Advanced Banking:**
  - **Scheduled & Recurring Transfers:** One-time, weekly, and monthly standing instructions leased via `FOR UPDATE SKIP LOCKED` with retry/failure notifications.
  - **Rule-Based Fraud Detection & Per-Customer Limits:** Velocity, 5x 90-day average anomaly detection, new beneficiary > ₹50,000 checks, repeat beneficiary window checks, configurable `FRAUD_HOLD_ENABLED` hold (`422`), and admin-managed per-customer daily/per-tx limit overrides.
  - **Fixed Deposits:** Lock principal into `FD_PRINCIPAL_POOL`, compute daily interest accrual, support maturity settlement and premature withdrawal penalties.
  - **Virtual Debit Cards:** Up to 3 virtual cards linked to active savings accounts with freeze/block controls, daily spend limit, and online/contactless/international channel toggles.
  - **Savings Goals & Analytics:** Envelope goals backed by `SAVINGS_GOAL_POOL` transfers, plus Recharts spending category & payee analytics.
  - **Notification Preferences & Admin Portal:** Per-event in-app/email toggles, live financial summary CSV exports, user/staff management, audit log inspection, system settings, and automated double-entry ledger reconciliation (`/api/v1/admin/reconciliation`).

---

## Quick Start

### Option A: Single-Command Docker Compose Stack (Recommended)

```bash
cp .env.example .env
docker compose up -d --build
```

- **Frontend Portal (Nginx):** `http://localhost:3000`
- **Backend API & Actuator Health:** `http://localhost:8080/actuator/health`
- **Mailpit Email Inbox:** `http://localhost:8025`
- **MySQL 8.4:** `localhost:3307` (configured via `DB_HOST_PORT` in `.env`)

### Option B: Local Development Mode (Hot Reload)

1. Start database & Mailpit:
   ```bash
   docker compose up -d mysql mailpit
   ```
2. Run Spring Boot backend (Java 21, `UTC` timezone):
   ```bash
   cd backend
   ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
   ```
3. Run Vite frontend:
   ```bash
   cd frontend
   npm install
   npm run dev
   ```
   Open `http://localhost:5173`.

---

## Demo Credentials (`dev` profile only)

Seeded automatically by `DevDataInitializer` when `SPRING_PROFILES_ACTIVE=dev`:

| Role | Email | Password | Transaction PIN |
| --- | --- | --- | --- |
| **Customer** | `customer@meridianbank.example.com` | `Customer!2026Bank` | `4829` |
| **Employee** | `employee@meridianbank.example.com` | `Employee!2026Bank` | — |
| **Admin** | `admin@meridianbank.example.com` | `Admin!2026Bank` | — |

---

## Project Structure

```text
.
├── .github/
│   ├── dependabot.yml             # Weekly Maven, npm, Docker, and Actions updates
│   └── github-actions-ci.yml      # GitHub Actions CI workflow (copy to .github/workflows/ci.yml)
├── backend/
│   ├── Dockerfile                 # Multi-stage JDK 21 builder -> non-root JRE 21 runtime
│   ├── pom.xml                    # Spring Boot 4.2.0, Testcontainers, OpenPDF, JaCoCo 0.8.13 gate
│   └── src/main/java/com/meridian/bank/
│       ├── account/               # Accounts, KYC uploads/review, Employee ops, Unfreeze requests
│       ├── admin/                 # Admin dashboard, reports CSV, settings, user limits, ledger reconciliation
│       ├── analytics/             # Spending breakdown by category & payee
│       ├── auth/                  # Auth, JWT/refresh rotation, OTP, profile, PIN security
│       ├── beneficiary/           # Beneficiaries & cooling-period enforcement
│       ├── card/                  # Virtual debit cards & channel controls
│       ├── common/                # Security config, RateLimitFilter, RFC 9457 error handler, UTC/Money utils
│       ├── deposit/               # Fixed deposits & daily accrual scheduler
│       ├── employee/              # Employee KYC decision endpoints
│       ├── fraud/                 # Rule-based fraud risk evaluator
│       ├── goal/                  # Savings goals backed by double-entry transfers
│       ├── notification/          # In-app notifications, email listeners & user preferences
│       ├── statement/             # Statement summaries & OpenPDF generator (statements + receipts)
│       ├── support/               # Customer support tickets & threaded replies
│       ├── transaction/           # Double-entry ledger posting, history, receipt & demo cash desk
│       └── transfer/              # P2P transfers, idempotency, pessimistic locks, scheduled transfers
├── deploy/
│   ├── README.md                  # AWS EC2 + Nginx + Let's Encrypt HTTPS deployment runbook
│   ├── deploy-ec2.sh              # Non-root rollout & health-verification script
│   ├── nginx-ec2.conf             # Production TLS reverse-proxy configuration
│   └── reset-demo-data.sql        # Demo data reset preserving schema & reference seeds
├── docs/
│   ├── architecture-and-adrs.md   # System workflows, transfer sequence diagram, ER diagram & ADRs
│   ├── demo-and-interview-guide.md# 5-minute demo script & 25 technical interview Q&As
│   ├── Meridian-Trust-Bank.postman_collection.json
│   └── Meridian-Trust-Bank.postman_environment.json
├── frontend/
│   ├── Dockerfile                 # Multi-stage Node 22 build -> Nginx 1.27 SPA runtime
│   ├── nginx.conf                 # Security headers, SPA fallback, /api reverse proxy
│   └── src/
│       ├── api/                   # Axios client with in-memory JWT & transparent refresh queue
│       ├── components/            # AppShell, AuthSplitLayout, ProtectedRoute, base UI primitives
│       └── pages/                 # Customer, Employee, Admin, Phase 2 & Design Styleguide views
├── .env.example
├── docker-compose.yml             # 4-service stack: mysql, mailpit, backend, frontend
└── docker-compose.prod.yml        # Production override (loopback ports, prod profile)
```

---

## REST API Summary (`/api/v1`)

Interactive OpenAPI / Swagger documentation is enabled in `dev` at `http://localhost:8080/swagger-ui.html` and disabled in `prod`.

| Domain | Base Path | Highlights |
| --- | --- | --- |
| Auth & Session | `/api/v1/auth` | Register, verify OTP, login, refresh cookie rotation, logout, password reset |
| Profile & Security | `/api/v1/profile`, `/api/v1/security` | Profile view/edit, change password, set/change/reset transaction PIN |
| Accounts & KYC | `/api/v1/accounts`, `/api/v1/kyc` | Account balances, masked reveal with PIN, KYC upload/status |
| Cash Desk & Ledger | `/api/v1/transactions`, `/api/v1/dashboard` | Search/filter ledger history, PDF receipts, simulated cash deposit/withdrawal (`dev`) |
| Beneficiaries & Transfers | `/api/v1/beneficiaries`, `/api/v1/transfers`, `/api/v1/scheduled-transfers` | Cooling-period beneficiaries, idempotent P2P transfers, standing instructions |
| Statements | `/api/v1/statements` | Summary JSON & official OpenPDF statement download |
| Phase 2 Customer | `/api/v1/deposits/fixed`, `/api/v1/cards`, `/api/v1/savings-goals`, `/api/v1/analytics` | Fixed deposits, virtual cards, savings goals, spending analytics |
| Support & Alerts | `/api/v1/support/tickets`, `/api/v1/notifications` | Ticket creation/replies, notification inbox & alert preferences |
| Employee Portal | `/api/v1/employee`, `/api/v1/employee/kyc` | KYC approve/reject, customer lookup, freeze/unfreeze requests, ticket management |
| Admin Portal | `/api/v1/admin`, `/api/v1/admin/unfreeze-requests` | KPIs, CSV reports, reconciliation, staff creation, per-customer limits, audit logs |

---

## Security & OWASP Controls

| OWASP Risk | Control Implemented |
| --- | --- |
| **A01 Broken Access Control** | Deny-by-default Spring Security filter chain, method-level `@PreAuthorize`, ownership scoping (`userId` checks on every resource), and React `ProtectedRoute` |
| **A02 Cryptographic Failures** | BCrypt password & transaction PIN hashing, SHA-256 OTP & refresh token hashing, HS256 JWT with >= 256-bit secret validation |
| **A03 Injection** | Spring Data JPA parameterized queries, Bean Validation + regex on account/IFSC/amounts, strict `fail-on-unknown-properties: true` |
| **A04 Insecure Design** | Double-entry ledger (`DEBIT == CREDIT`), pessimistic write locks ordered ascending by PK, idempotency conflict detection, cooling periods, maker-checker unfreezing |
| **A05 Security Misconfiguration** | `open-in-view: false`, RFC 9457 ProblemDetail without stack traces, strict CSP/frame/nosniff headers, Swagger/Demo Cash Desk off in `prod` |
| **A07 Authentication Failures** | Short-lived in-memory JWT, rotating `HttpOnly; SameSite=Lax` refresh cookie, token family revocation on reuse, 5-attempt lockout, Bucket4j rate limits |
| **A09 Logging & Monitoring Failures** | Correlation IDs (`X-Request-Id`), masked PII in logs/UI, immutable `audit_logs` table, `/actuator/health` liveness probe |

---

## Testing & Quality Gates

- **Backend Unit, Integration, Concurrency & Security Suite (Testcontainers MySQL 8.4 + JaCoCo >= 80% service gate):**
  ```bash
  cd backend
  ./mvnw clean verify
  ```
  Inspect JaCoCo coverage report at `backend/target/site/jacoco/index.html`.
- **Frontend Lint, Component Tests & Production Build:**
  ```bash
  cd frontend
  npm run lint
  npm test
  npm run build
  ```
- **Further Documentation:**
  - [Architecture, Transfer Sequence, ER Diagram & ADRs](docs/architecture-and-adrs.md)
  - [5-Minute Demo Script & Interview Cheat Sheet](docs/demo-and-interview-guide.md)
  - [Production EC2 + TLS Deployment Guide](deploy/README.md)
