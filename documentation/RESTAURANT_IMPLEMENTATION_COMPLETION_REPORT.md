# Restaurant Implementation Completion Report

Tracks the "complete every missing feature and gap" brief (started 2026-12-13). Each session resumes from the first
unchecked item below. A box is ticked only when backend, database, frontend and tests for it are done and passing.

Status legend used in the final column of each feature section:
**Done** (implemented and tested) · **Awaiting provider** (built, needs external credentials/config) · **Partial** · **Not started**

## Branches and migrations

- Integration branch `feature/system-completion`, cut from `feature/customer-enhancements` at `bfa7be1`
  (that line is not merged to `main` yet; it is 174 commits ahead).
- One sub-branch per feature, `feature/sc-<name>`, merged into the integration branch with `--no-ff`.
- Migrations start at **V61** (V60 was the last on the customer-enhancements line).
- Each migration is checked by booting the app against a copy of the seeded Docker PostgreSQL database
  (`rm_sc_check`), because the test suite runs on H2 with Flyway disabled.

## Phase order

Phase order follows the brief. Phase 1 (bootstrap) first because it is self-contained and unblocks clean installs.

## Checklist

### Phase 1: Foundation and security
- [x] Architecture audit (see "Existing implementation discovered" in each section)
- [x] First-administrator bootstrap (§7): detection, setup page, one-time token, concurrency lock, strong password, audit, auto-close, recovery

### Phase 2: HR completion
- [ ] HR Performance management (§2): cycles, templates, criteria and weights, evaluations (manager/self/supervisor/peer), weighted score, release, history, dashboard, export, permissions
- [ ] HR Training and development (§3): courses, enrolment and requests, approval, attendance, completion, assessment, certificates, history, dashboard, export
- [ ] Performance → training recommendations → assignments, with traceability (§3.5)

### Phase 3: HR operational
- [ ] Payroll disbursement through a provider (§4): provider interface, statuses, idempotency, callbacks, status checks, retries, reconciliation, failed-transfer report
- [ ] Offline POS clocking (§5): persistent local queue, event ids, sync, idempotent endpoint, conflict flagging for HR, status UI

### Phase 4: Reservations and money
- [ ] Optional dine-in prepayment (§6): policy by table/party size/period, fixed or %, refundable flag, customer and staff flows, cash deposits
- [ ] Collect reservation fees above the deposit (§9.1)
- [ ] Deposit allocation across charges and bills, with history and balance (§9.2, §9.3)
- [ ] Automatic deposit refund retries with backoff, idempotency, manual review (§10)

### Phase 5: Order management
- [ ] Customer order editing (§8)
- [ ] Course (dining) order editing (§11.1)
- [ ] Group order editing (§11.2)
- [ ] Split bill editing (§11.3)
- [ ] Overpayment refunds when a deposit covers the edited order (§11.4)

### Phase 6: Tables and legacy
- [ ] Shared, real-time QR table carts (§12)
- [ ] Tracking codes for orders created before V56 (§13)
- [ ] Restaurant timezone on schedules and attendance (§14)

### Phase 7: Integration and QA
- [ ] Notifications for the new events (§16)
- [ ] Audit coverage for the new sensitive operations (§17)
- [ ] Financial ledger consistency review (§15)
- [ ] Full regression run (backend, web, mobile) and documentation sync

---

## 1. First-administrator bootstrap (§7) — **Done**

**Existing implementation discovered.** No bootstrap existed: `scripts/dev/seed_local.py` registers a customer and
promotes it to ADMIN with SQL. `restaurant_profile` (singleton row) holds restaurant details; branches via `BranchEntity`.

**Design.**
- Setup is open only while there is **no active ADMIN user**.
- It always needs a setup token in the `X-Setup-Token` header:
  - `SETUP_TOKEN` (`app.setup.token`) when the operator sets it, or
  - on a fresh installation without one, a random 192-bit token generated at startup and written once to the server
    log (only someone who can read the server's log can claim the installation). It lives in memory only and is
    cleared when setup completes; a restart issues a new one.
- **Recovery** (setup was done once, but no active admin is left) is possible only with a configured `SETUP_TOKEN`;
  a generated token is never accepted again after the first setup. Recoveries are counted on the setup row.
- **Concurrency:** `system_setup` has one row (`id = 1`), locked with `SELECT … FOR UPDATE` inside the setup
  transaction; the "no admin yet" check runs under that lock, so concurrent requests create exactly one admin.
  Where the row is missing (databases built without Flyway), it is inserted first and a racing insert fails on the key.
- Password rule: 10–128 characters with letters and digits; BCrypt as for every account.
- Audit: `SYSTEM_SETUP_COMPLETED` with mode (INITIAL/RECOVERY). Rate limited with the auth bucket.
- Existing installations: V61 marks setup complete when an ADMIN already exists.

**Files created.** `backend/.../setup/SystemSetupEntity.java`, `SystemSetupRepository.java`, `SetupService.java`,
`SetupController.java`; `V61__system_setup.sql`; `web/src/app/setup/page.tsx`, `web/src/features/setup/SetupForm.tsx`;
tests `SetupIntegrationTest.java`, `SetupRecoveryIntegrationTest.java`, `web/src/features/setup/setup.test.tsx`.

**Files modified.** `SecurityConfig` (public `GET /setup/status`, `POST /setup/admin`), `RateLimitFilter`,
`UserRepository.existsByRoleAndActiveTrue`, `AuditAction.SYSTEM_SETUP_COMPLETED`, `application.yml` (`app.setup.token`),
`BaseIntegrationTest` (cleanup), web `apiClient.ts`, API proxy (forwards `x-setup-token`), login page (shows
"Run initial setup" only while setup is required).

**API.** `GET /setup/status` → `{setupRequired, mode: INITIAL|RECOVERY|COMPLETE, tokenConfigured}`;
`POST /setup/admin` (header `X-Setup-Token`) `{admin{name,phone,email?,password}, restaurant?{name,address,phone,email,currency}, branch?{code,name}}` → 201.

**Tests.** Backend 8 (fresh status, missing/wrong token, weak password, full setup + sign-in + closed afterwards,
existing admin, 4 concurrent requests → exactly one admin, recovery refused without configured token, recovery with
configured token). Web 7 (validation, payload, submit, server error, recovery form).

**Fresh installation.**
1. Start the backend. With no admin it logs a boxed "one-time setup token" (or set `SETUP_TOKEN` beforehand).
2. Open `https://<web>/setup`, paste the token, fill in the administrator, restaurant and optional first branch.
3. The page signs the new admin in. Setup is closed from then on.

**Recovery (every administrator disabled or lost).** Set `SETUP_TOKEN` to a long random value, restart the backend,
open `/setup`, create a new administrator, then remove `SETUP_TOKEN` and restart. Old accounts and data are kept.

**Remaining limitations.** The dev seed script still promotes its first account with SQL (it works unchanged;
after it, setup reports COMPLETE).

---

## Session log

- 2026-12-13: branches created; Phase 1 bootstrap implemented and tested.
