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
- [x] HR Performance management (§2): cycles, templates, criteria and weights, evaluations (manager/self/supervisor/peer), weighted score, release, history, dashboard, export, permissions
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

## 2. HR Performance management (§2) — **Done**

**Existing implementation discovered.** Only the permission `hr.performance.manage` existed (HR and ADMIN by default;
grantable). Employees already carry `reportingManager`, department and primary branch; `PushNotificationService.notifyUsers`
and `HrAuditService` are reused.

**Design.**
- **Template**: rating scale (e.g. 1–5) and weighted criteria. Once a cycle uses it, scale and criteria are frozen
  (rename/archive only), so past scores keep their meaning.
- **Cycle**: one template, a review period, self-assessment and review deadlines, options for self-assessment and
  peer reviews. DRAFT → OPEN (evaluators notified) → CLOSED.
- **Participants**: by employee, department or branch (active/on-leave only, branches the user can see). Each review
  stores the employee's branch and department at that time (branch isolation and reporting).
- **Evaluations**: MANAGER (the reporting manager, added automatically when they have a login), SELF (when enabled and
  the employee has a login), SUPERVISOR and PEER (peer only when the cycle allows) added by HR. Each holds a rating per
  criterion, strengths, areas to improve, goals achieved, challenges, training recommendations and comments. Drafts,
  then submit (all criteria required). Optimistic version check against concurrent edits.
- **Scores**: evaluation score = Σ(rating × weight) / Σ(weight). Overall = mean of submitted manager and supervisor
  scores (self and peer inform HR but cannot raise the score). Labels by position on the scale: Outstanding ≥ 87.5 %,
  Exceeds ≥ 70 %, Meets ≥ 45 %, Needs improvement ≥ 25 %, else Unsatisfactory.
- **Review status**: PENDING → IN_PROGRESS → SUBMITTED (all evaluations in) → REVIEWED (HR finalised: score, label,
  recommendations, development objectives, private HR notes) → COMPLETED (released; the employee is notified).
- **Employee view**: only released reviews, only submitted evaluations, peers shown as "A colleague", HR notes hidden.
- **Dashboard**: counts by status, outstanding and overdue evaluations, average score, by department, by branch, trend
  across cycles. CSV export per cycle (formula-injection safe).

**Permissions.** `hr.performance.manage`: templates, cycles, participants, evaluators, finalise, release, history,
dashboard, export, limited to visible branches (a review outside them answers 404). Evaluators: only their own
evaluations, only while the cycle is open. Employees: their self-assessment and released reviews.

**Database.** `V62__hr_performance.sql`: `hr_review_templates`, `hr_review_criteria`, `hr_review_cycles`, `hr_reviews`
(unique cycle + employee), `hr_review_evaluations` (unique review + evaluator + kind), `hr_review_ratings`.

**API** (`/hr/performance`). `GET/POST /templates`, `PUT /templates/{id}`; `GET/POST /cycles`, `GET/PUT /cycles/{id}`,
`POST /cycles/{id}/participants|open|close`, `GET /cycles/{id}/export`; `GET/DELETE /reviews/{id}`,
`POST /reviews/{id}/evaluators|finalize|release`; `GET/PUT/DELETE /evaluations/{id}`; `GET /my-evaluations`, `GET /my-reviews`;
`GET /employees/{id}/history`; `GET /dashboard?cycleId&branchId`; `GET /evaluator-candidates`.

**Web.** `/hr/performance` (Overview, Review cycles, Templates); `/hr/performance/cycles/[id]` (participants by
employee/department/branch, open/close with confirmation, CSV, review drawer with evaluators, finalise, release with
confirmation); `/hr/my-reviews` and `/hr/my-reviews/evaluations/[id]` (rating form with live weighted score, draft,
confirmed submit); Performance tab on the employee page. Navigation: "Performance" (permission), "My Reviews" (linked
employees).

**Audit.** `HR_PERFORMANCE_CHANGED` (templates, cycles, participants, evaluators, export),
`HR_PERFORMANCE_EVALUATION_SUBMITTED`, `HR_PERFORMANCE_REVIEW_FINALIZED`, `HR_PERFORMANCE_REVIEW_RELEASED`.

**Tests.** Backend `HrPerformanceIntegrationTest` (4: full cycle with weighted scores, self excluded from the overall,
release visibility, history, dashboard, CSV, audit; finalising needs a manager/supervisor evaluation; permissions and
branch isolation, peer/self rules; template frozen once used) and `PerformanceScoringTest` (5). Web
`performance.test.tsx` (8) and updated navigation tests. V62 applied on the PostgreSQL copy and the flow
smoke-tested there with the seeded staff (14 reviews from one branch, open, dashboard, export).

**Remaining limitations.** Turning review training recommendations into training assignments is §3.5 (next step).

---

## Session log

- 2026-12-13: branches created; Phase 1 bootstrap implemented and tested; HR Performance implemented and tested.
