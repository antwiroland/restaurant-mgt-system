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
- [x] HR Training and development (§3): courses, enrolment and requests, approval, attendance, completion, assessment, certificates, history, dashboard, export
- [x] Performance → training recommendations → assignments, with traceability (§3.5)

### Phase 3: HR operational
- [x] Payroll disbursement through a provider (§4): provider interface, statuses, idempotency, callbacks, status checks, retries, reconciliation, failed-transfer report (awaiting provider credentials for live transfers)
- [ ] Offline POS clocking (§5): persistent local queue, event ids, sync, idempotent endpoint, conflict flagging for HR, status UI

### Additional requirement
- [x] Centralised admin settings: typed settings tables (V65), runtime effect, branch overrides, view/manage permissions, encrypted write-only secrets, audit, one-time import of old configuration, Settings UI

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

**Remaining limitations.** None known. Review training recommendations flow into Training (§3.5, below).

---

## 3. HR Training and development (§3, §3.5) — **Done**

**Existing implementation discovered.** The permission `hr.training.manage` and the document type
`TRAINING_CERTIFICATE` already existed; nothing else. Certificates reuse `HrDocumentService` (private storage, file
type checked by magic bytes, 5 MB limit, removed again if the transaction rolls back).

**Design.**
- **Course**: title, description, category, internal/external, provider, trainer, location, dates, duration (hours),
  cost per participant, optional maximum, prerequisites (free text plus an optional required course), certificate
  validity in months, and a branch (empty = organisation-wide, only for HR who see every branch).
  PLANNED ⇄ OPEN → IN_PROGRESS → COMPLETED, or CANCELLED (pending requests rejected, places withdrawn, people notified).
  A course cannot be completed while anyone still has a place without a result.
- **Enrolment** (one per course and employee): REQUESTED → ENROLLED or REJECTED; ENROLLED → COMPLETED / FAILED /
  INCOMPLETE, or WITHDRAWN. Source ASSIGNED (HR), REQUESTED (employee) or RECOMMENDED (from a review).
  HR assigns by employee, department or branch (active and on-leave staff in visible branches). The maximum and the
  required course are checked for every person; anyone skipped is listed with the reason, and HR can override the
  prerequisite on purpose. The maximum cannot be lowered below places already taken.
- **Attendance and results**: hours attended, result, result date (not in the future), assessment score, note.
  Completion sets the certificate expiry from the course validity unless given. A certificate upload is stored as
  the employee's `TRAINING_CERTIFICATE` document and linked to the enrolment.
- **Employees**: see planned/open courses for their branch or the whole organisation with places left, request a
  place with a reason, withdraw a request or a place until the course starts, and see their own record (hours,
  results, certificates; cost hidden).
- **Totals**: hours = hours attended, otherwise the course duration for completed courses. Spend = cost per
  participant × people who took part (completed, failed or incomplete).
- **Dashboard** (date range): employees trained, completion rate, spend, hours and hours per trained employee, pending
  requests, open recommendations, by department and by branch, certificates expiring within 60 days or expired,
  failed/incomplete. CSV export with one row per enrolment (formula-injection safe).
- **§3.5 Performance → training.** When HR finalises a performance review, each submitted evaluation's training
  recommendation becomes an OPEN recommendation (one per evaluation; safe to repeat). HR assigns it to a course,
  creating a RECOMMENDED enrolment that keeps the recommendation id, so the chain review → recommendation → enrolment →
  result is traceable. Otherwise HR dismisses it.

**Permissions.** `hr.training.manage`, limited to visible branches (a course, enrolment or recommendation outside
them answers 404; enrolling someone outside them answers 403). Self-service needs a linked employee record.

**Database.** `V63__hr_training.sql`: `hr_training_courses`, `hr_training_recommendations` (unique evaluation),
`hr_training_enrollments` (unique course + employee, optimistic version, certificate document link).

**API** (`/hr/training`). `GET/POST /courses`, `GET/PUT /courses/{id}`, `POST /courses/{id}/status|enroll|request`;
`POST /enrollments/{id}/decision|attendance|result|withdraw`, `POST /enrollments/{id}/certificate` (multipart);
`GET /employees/{id}`; `GET/POST /recommendations`, `POST /recommendations/{id}/assign|dismiss`;
`GET /dashboard`, `GET /export` (`from`, `to`, `branchId`); `GET /catalog`, `GET /me`.

**Web.** `/hr/training` (Overview with CSV export, Courses, Review recommendations); `/hr/training/courses/[id]`
(edit, assign by employee/department/branch, approve or reject requests, record attendance/result/certificate,
download certificates, status changes with confirmation); `/hr/my-training` (record, withdraw, request a place);
Training tab on the employee page. Navigation: "Training" (permission), "My Training" (linked employees).

**Notifications.** Push to the employee on assignment, approval or rejection, completion and course cancellation.

**Audit.** `HR_TRAINING_CHANGED` (courses, status, recommendations, export), `HR_TRAINING_ENROLLMENT_CHANGED`
(assign, request, decision, withdraw), `HR_TRAINING_RESULT_RECORDED` (attendance, result, certificate).

**Tests.** Backend `HrTrainingIntegrationTest` (4: capacity, attendance, result, certificate stored as an
employee document, record totals, dashboard, CSV, audit; request, prerequisite override, withdraw and re-request,
cancellation; permissions and branch isolation, maximum not below places taken; review recommendation → assignment
with traceability). Web `training.test.tsx` (8) and updated navigation tests. V63 applied on the PostgreSQL copy
(schema validated at startup); smoke test as the seeded admin: course with 5 places, one branch assigned (5 added,
9 skipped as full), dashboard, recommendations, export, catalogue and own record all 200, cancellation 200.

**Remaining limitations.** No training calendar view (courses are listed by date). The mobile app has no training
screen; staff use the web self-service page.

---

## 4. Payroll disbursement through a payout provider (§4) — **Done / Awaiting provider credentials**

The workflow is complete and tested against a mocked provider. No real transfer has been made: sending needs a
Paystack secret key with Transfers enabled (`PAYROLL_DISBURSEMENT_PROVIDER=paystack`, `PAYSTACK_SECRET_KEY=sk_…`).
Until then the provider is "none", and batches can be prepared and approved but sending answers 503 with the reason.

**Existing implementation discovered.** Payroll runs went FINALIZED → PAID by recording a manual payment per payslip
(method and reference), and offered bank/Mobile Money CSV files for bulk upload. Payout details were stored as
plain text. Paystack was already integrated for customer payments (`PaystackClient`, signed webhook at
`POST /payments/webhook`, HMAC-SHA512).

**Design.**
- **Batch** (one finalized run, optionally chosen payslips): DRAFT → PENDING_APPROVAL → APPROVED → PROCESSING →
  SUCCESSFUL / FAILED, or CANCELLED before sending. Number `PB-yyyyMM-NNNN`. Left out, each with the reason:
  already paid, nothing to pay, in another open batch, cash, missing or invalid details, or a bank not chosen from
  the provider's list.
- **Payment** (one per payslip): QUEUED → PROCESSING → SUCCESSFUL / FAILED / REVERSED, or CANCELLED. Each one
  snapshots the destination: the account number is encrypted, the label is masked, and a keyed fingerprint is kept.
  The reference `prl-<payment id>-<attempt>` is the provider's idempotency key. A unique partial index stops a payslip
  being in two live payments.
- **Explicit authorisation.**
  - The approver must have `hr.payroll.approve`.
  - The approver must not be the person who prepared or submitted the batch, and must not be paid in it.
  - The approver must re-type the exact total.
  - Destinations are re-checked at approval and again just before each transfer. A change after approval stops that
    payment (FAILED, "Payout details changed after approval"), so nothing goes to an account nobody approved.
  - Sending needs `hr.payroll.pay` and an approved batch.
- **Never paid on submission.**
  - Before calling the provider, the payment is committed as PROCESSING with "outcome unknown".
  - A payslip is marked paid only when the provider reports success, either in the transfer response, a verify call,
    or a signed `transfer.success` webhook.
  - When every payslip in the run is paid, the run becomes PAID.
  - `transfer.failed` and `transfer.reversed` un-pay the payslip, and the run goes back to FINALIZED.
- **Unknown outcomes.**
  - A timeout, a 5xx, a 429, or a duplicate-reference answer leaves the payment PROCESSING and unconfirmed.
  - Retry always verifies with the provider first:
    - success or pending: nothing is resent;
    - not found: resent with the same reference, so the provider deduplicates it;
    - failed: a new attempt with a new reference;
    - provider unreachable: 503, nothing is resent.
  - A scheduled reconciliation (every 5 minutes) verifies payments PROCESSING for more than 5 minutes. It never
    resends.
- **Webhooks.** Transfer events arrive on the existing signed endpoint (`TransferEventHandler`) and are deduplicated
  by provider event id. An event for an earlier attempt's reference is recorded. If an earlier attempt succeeded
  while a later one exists, a possible double payment is logged and audited.
- **Manual payment.** Recording a payment by hand is refused for a payslip in an open batch. A failed or reversed
  payment can be taken out (with a reason) so the person can be paid another way.
- **Failed-transfer report.** The batch page lists each payment's status, failure reason, attempts and full event
  history (recipient, send, verify, callback, manual). The batch list shows payments that are awaiting confirmation.

**Security.**
- **Encryption at rest.** Payout numbers are encrypted with AES-256-GCM in `hr_employees.bank_account_number` and
  `momo_number`, and in `hr_payout_items.account_number` (format `enc:v1:<key id>:…`).
- **Key source.** The key comes from `DATA_ENCRYPTION_KEY` (base64, 32 bytes), or from a key file generated once
  with owner-only permissions (`DATA_ENCRYPTION_KEY_FILE`; a Docker volume in compose). `DATA_ENCRYPTION_PREVIOUS_KEYS`
  allows key rotation.
- **Migration of existing data.** On startup, values stored in plain text before this change, or written with a
  previous key, are re-encrypted.
- **Startup checks.** The app refuses to start, before the web server opens, if stored values were written with a
  key that is not configured. When it refuses this way, it deletes any key it generated during that start.
- **Secrets and logs.**
  - No secret is in source control.
  - Provider logs carry only the path (with the reference masked), the status code and the provider's message.
  - The audit trail records no amounts and no account numbers.

**Database.** `V64__payroll_disbursement.sql`: widens the payout number columns and adds `bank_code`. Creates
`hr_payout_batches`, `hr_payout_items` (unique reference; one live payment per payslip) and `hr_payout_events`
(unique provider event id).

**API** (`/hr/payroll/payouts`).
- `GET /provider`, `GET /banks`, `GET ?runId=`, `POST /`, `GET /{id}`, `DELETE /{id}/items/{itemId}`
- `POST /{id}/submit|approve|reject|cancel|send`
- `POST /items/{itemId}/check|retry|cancel`

**Web.**
- Payroll page: a "Payouts" tab listing all batches.
- Run drawer: "Pay through the payout provider" lets you prepare a batch and shows who was left out and why.
- `/hr/payroll/payouts/[id]`:
  - submit, approve (with the typed total), send back, cancel and send, each with a confirmation;
  - per payment: check, retry, take out and history;
  - banners when no provider is configured and for unconfirmed payments.
- Payout details: when a provider is configured, the bank is chosen from the provider's bank list, which sets the
  bank code.
- Shared `Modal` fix: an inline `onClose` no longer steals focus on every re-render.

**Notifications.** A push to the employee when their salary is confirmed sent.

**Audit.** `HR_PAYOUT_BATCH_CHANGED` (create, remove, submit, approve, reject, cancel, send) and
`HR_PAYOUT_PAYMENT_CHANGED` (each status change, retry, take out, possible double payment).

**Tests.**
- **Backend `HrPayrollDisbursementIntegrationTest` (4).**
  - Approval rules, sending, callbacks, duplicate events, the run moving to PAID, manual payment blocked, and
    encryption checked in the database.
  - Unknown outcome: verified before any resend, no resend when the provider can't be reached, and a resend with the
    same reference when the transfer was never received.
  - Definite failure: retried with a new reference; reversal un-pays the payslip; a payment taken out.
  - A detail change after approval stops payment; an unconfigured provider answers 503; a second batch is refused;
    permissions.
- **Unit tests:** `DataEncryptorTest` (6) and `PaystackPayoutProviderTest` (4: pesewas, error mapping, verify
  statuses, networks).
- **Regression:** payroll (9) and payment/webhook (56) tests pass.
- **Web:** `payouts.test.tsx` (8); the full web suite passes (189).
- **PostgreSQL copy:**
  - V64 applied and the schema validated.
  - 21 plain-text payout numbers were encrypted on first start and read back correctly.
  - A batch was built from a finalized run (5 Mobile Money payments; bank accounts left out because no provider bank
    is chosen).
  - Self-approval answered 403.
  - Startup without the key was refused before the server opened, and no key file was left.
  - With the key restored, startup succeeded.

**Remaining limitations.**
- Only Paystack is implemented (as a `PayoutProvider` bean, so others can be added).
- No transfer OTP handling: Paystack OTP must be disabled for API transfers. Payments needing OTP stay PROCESSING
  with the provider's message.
- Bank accounts saved before this change need their bank chosen from the provider's list once a provider is
  configured.
- There is no live end-to-end test until credentials exist.
- The bank and Mobile Money CSV payment files remain as the manual alternative.

---

## 5. Centralised admin settings (additional requirement) — **Done**

Operational configuration has moved out of `application.yml` and environment variables into **Settings**
(`/settings`, web). Each change takes effect without a restart or redeploy.

**Existing implementation discovered.**
- Most behaviour was configured through `@ConfigurationProperties` and `@Value` keys (`spring.mail.*`,
  `payments.*`, `app.*`, `payroll.disbursement.*`) backed by environment variables, so every change needed a redeploy.
- Editors that already existed in the app were the restaurant profile (`/restaurant`), reservation deposits (admin
  panel), and HR rule tabs (attendance rules, scheduling limits, overtime rules, payroll deductions).

**Database: V65 `settings_*` tables** (typed columns, not a key-value table).
- Singleton rows (`id = 1`), each with a `version` (optimistic locking), `updated_at` and `updated_by`:
  `settings_mail`, `settings_payments`, `settings_loyalty`, `settings_hr`, `settings_inventory`, `settings_email`,
  `settings_notifications`, `settings_payroll`.
- Organisation row (`branch_id` null) plus optional branch rows: `settings_orders`, `settings_tables`. A null
  column in a branch row means "inherit from the organisation".
- Other tables: `settings_email_templates` (one row per customised template) and `settings_user_permissions`
  (per-user view/manage grants).
- Secrets are encrypted at rest with the existing `EncryptedStringConverter` (`enc:v1:`). This covers the SMTP
  password, Paystack secret key, Expo token, Hubtel secret, Arkesel key and WhatsApp token.
- API responses carry only a `…Set` flag for each secret. The value is write-only: it is never returned or logged.

**Sections and what each one drives.**
| Section | Drives |
|---|---|
| General | Restaurant profile (name, currency, contact). Name used in OTP, recovery, waybill, QR and reservation messages; currency used in payments, contracts and order minimums |
| Mail | SMTP gateway (read on every send), test connection, test email |
| Payments | Methods on/off (cash, Mobile Money, card); gateway (simulated or Paystack) and mode; keys; checkout channels; callback URL; open-shift rule for cash; pending re-check delay; webhook signature key |
| Orders (branch) | Accepting online orders and paused message, pickup and delivery switches, minimum order, customer cancellation, unpaid pickup expiry, group order expiry, feedback window, default branch |
| Tables (branch) | QR ordering, online reservations, reservation messages, hold and no-show windows, served-unpaid and bill-waiting alerts, reservation deposits |
| Loyalty | Enabled, earn rate, point value, minimum and maximum redemption, eligible order types, notification on earn |
| HR | Clock PIN attempts and lockout, non-working days. Also hosts the attendance rules, scheduling limits and overtime editors (moved from the HR pages) |
| Inventory | Block sales on insufficient stock; low-stock alerts |
| Email | Master switch, staff copy address, templates (order confirmation, payment receipt, refund, reservation booked/confirmed/cancelled, payslip available) with placeholder checks and preview |
| Notifications | Push (Expo or log), SMS (Hubtel or Arkesel), WhatsApp (Meta), per-category push switches, test SMS |
| Payroll | Payout provider, payout re-check delay, payslip notifications; payroll deduction rules editor (moved from the payroll page) |
| Access | Per-user grants (administrators only) |

**Effect without restart.**
- `SettingsService` serves effective values from a 30-second cache, which is cleared on every save.
- Gateways (SMTP, Paystack, SMS, WhatsApp, payout provider) are routing beans. They read settings on each call and
  rebuild their HTTP client when the version changes.

**Permissions** (viewing and changing are separate):
- Administrators: every section and the Access page.
- Managers: view General, Orders, Tables, Loyalty and Inventory.
- `hr.settings.manage`: manage HR. Payroll approvers and finalisers: view Payroll only.
- `store.settings.manage`: manage Inventory.
- Anyone else: only through an administrator's grant (`settings.<section>.view|manage`).
- Organisation-level Orders and Tables values need an administrator. Other editors change only their own branch.
- Payments, Mail, Notifications and Payroll are sensitive. They are never granted by role except to administrators;
  Payroll is otherwise limited to HR and finance approvers.
- Saving with a stale `version` answers 409. Every change is audited (`SETTINGS_CHANGED`, `SETTINGS_ACCESS_CHANGED`; the import as `SETTINGS_IMPORTED`)
  with the changed field names, never secret values.

**Migration of existing configuration.**
- `LegacySettingsImporter` runs once at startup for each section that has no row yet.
- It reads the old property key, falling back to the old environment variable, and saves the result as that
  section's first version, so existing deployments keep their behaviour.
- Imported variables include: `SPRING_MAIL_HOST`/`SMTP_*`, `EMAIL_FROM`, `PAYSTACK_SECRET_KEY`, `PAYSTACK_MODE`,
  `PAYSTACK_CALLBACK_URL`, `PAYMENTS_DEFAULT_CURRENCY`, `VENUE_NAME`, `SHIFTS_REQUIRE_OPEN_FOR_CASH`,
  `ORDERS_UNPAID_PICKUP_EXPIRE_AFTER_MINUTES`, `GROUP_ORDER_IDLE_EXPIRY_HOURS`, `FEEDBACK_CUSTOMER_WINDOW_DAYS`,
  `ORDER_DEFAULT_BRANCH_CODE`, `RESERVATION_*`, `TABLES_*`, `LOYALTY_*`, `HR_CLOCK_PIN_*`,
  `HR_LEAVE_NON_WORKING_DAYS`, `HR_DEFAULT_*`, `INVENTORY_BLOCK_WHEN_INSUFFICIENT`, `PUSH_PROVIDER`,
  `EXPO_ACCESS_TOKEN`, `SMS_PROVIDER`, `HUBTEL_*`, `ARKESEL_API_KEY`, `SMS_SENDER_ID`, `WHATSAPP_*`,
  `NOTIFICATIONS_DEFAULT_COUNTRY_CODE`, `PAYROLL_DISBURSEMENT_PROVIDER` and `PAYROLL_PAYOUT_RECONCILE_AFTER_MINUTES`.
- After the first start these variables are no longer read and can be removed from deployment files.
- Their keys are removed from `application.yml`. What remains there is technical only: datasource, Redis, JWT,
  encryption key, provider base URLs and API versions, and the public web URL.

**Frontend.**
- `/settings` has a sidebar showing only the sections the user can view, with descriptions.
- Each section has save, reset, validation, loading and error states, a conflict message with reload, and an
  unsaved-changes warning.
- Sensitive changes ask for confirmation, for example: replacing a key, going live, switching the gateway, pausing
  orders, or changing the currency.
- Secret fields show only "Saved" or "Not set", with a "Remove" option.
- Read-only viewers see values with every control disabled.
- `/restaurant` redirects to `/settings/general`. The HR rules tabs and the reservation deposit editor link to their
  new Settings pages, so each setting has one editor.

**Tests.**
- Backend `AdminSettingsIntegrationTest` (11 tests):
  - role access and grants
  - Paystack secret encrypted, never returned, and the webhook re-keyed
  - payment validation; cash switched off
  - stale version → 409
  - mail password write-only
  - branch override precedence and removal
  - minimum order and cancellation rules
  - import of old configuration
  - email templates
- Existing payment, shift and notification tests were updated to read from settings.
- Web `features/settings/settings.test.tsx` (9 tests): secret never shown, confirmation before replacing it,
  untouched secret kept, method validation, 409 conflict and reload, read-only viewers, branch inheritance and save,
  template placeholder check, sidebar and section access.

**Checked on PostgreSQL (`rm_sc_check`, a copy of the seeded database).**
- V65 applied and the schema validated.
- The first start created all 10 sections from the environment (audited as `SETTINGS_IMPORTED`). The venue name,
  loyalty rate and clock-PIN attempts matched the variables. The Paystack key was stored as `enc:v1:…`.
  `PAYSTACK_MODE=test` gave the simulated gateway, as the old stub mode did.
- `GET /settings/payments` returned only `paystackSecretKeySet: true`. A cashier got 403.
- An admin saved a loyalty change (audited `SETTINGS_CHANGED`); re-sending the same version got 409.
- After a restart with different old variables, the saved value was kept and nothing was imported again.

**Remaining limitations.**
- The settings cache is per instance: with several backend instances, another instance picks up a change within
  30 seconds.
- Technical deployment values (database, JWT, encryption key, provider base URLs) stay in the environment by design.
- Disabling a payment method does not affect payments already in progress.

---

## Session log

- 2026-12-13: branches created; Phase 1 bootstrap implemented and tested; HR Performance implemented and tested. HR Training (with §3.5 review recommendations) implemented and tested; Phase 2 complete.
- 2026-12-13: Phase 3 §4 payroll disbursement implemented and tested (provider workflow, encryption at rest); live transfers await Paystack credentials.
- 2026-12-14: centralised admin settings implemented (V65, Settings UI, import of old configuration); HR rule tabs and restaurant profile moved into Settings.
- 2026-12-15: QR phone-check request loop fixed (`feature/sc-qr-request-loop`); server-side staff search on Settings > Access (`feature/sc-staff-access-search`); central notification system (V69, `feature/sc-notification-center`).

## Occupied table QR scanning and phone verification (2026-12-15, `feature/sc-table-qr-verify`)

A guest who scans the QR code of a table with an open session sees nothing about it until they enter the phone
number on that session's orders. The check happens on the server; the stored number is never sent to the device.

- **Session** = the table's current sitting (orders since `guest_history_from` that are not all settled), reused from
  `TableSittingService`. Its phone numbers are the `guest_phone` / `customer_phone` on those orders, normalised to E.164
  with `PhoneNormalizer` (so `024XXXXXXX`, `+23324XXXXXXX`, `23324XXXXXXX` and `24XXXXXXX` match; no partial matching).
- **V68 `table_guest_access`**: a verified guest's access grant (table, keyed hash of the token, keyed hash of the phone,
  expiry, last use, revoked). Plain tokens and numbers are never stored. Expired grants are purged nightly.
- **API**: `POST /tables/public/{qrToken}/access {phone}` returns `{accessToken, expiresAt, tableNumber,
  joinedExistingSession}` or 403 with exactly "Table Occupied. Please scan a different table." Free table: any valid
  number starts a new session. `POST /tables/scan` now also returns `requiresVerification`.
- **Guard**: `TableGuestAccessInterceptor` covers every guest endpoint addressed by a table's QR token
  (`/orders/public/dine-in/tables/**`, `/dining/public/tables/**`, `/tables/public/*/requests`). It needs header
  `X-Table-Access`, re-checked on each request against the table's *current* session. Order-specific endpoints also
  require that the order is at that table and is the guest's own or in the session they verified. Placing a QR order
  (`POST /orders/public/dine-in`, `/dining/public/tables/{t}/items`) needs the token and the verified phone. A signed-in
  customer ordering to an occupied table through `POST /orders` must be part of the session (account phone on it, or a
  verified token); a bare `tableId` from a customer is refused.
- **Limits and logs**: failed numbers per table and IP: 5 per 15 minutes (`app.table-access.*`), plus the per-IP
  `codes` rate limit on the endpoint. Logs show only the last three digits.
- **Realtime**: the public table topics (`/topic/public.tables.{token}.orders|requests|courses`) now carry only the
  event name; pages reload through the guarded endpoints.
- **Staff-opened tables**: a session started by staff without a guest phone cannot be opened by scanning (staff can
  record the guest's number on a POS order with `customerPhone`).
- **Web**: `/scan/[token]` decides access before loading anything. An occupied table shows `TableAccessGate`
  (branding, table number, "This table is currently occupied.", phone, Continue). A wrong number shows the exact
  message plus "Scan another table" (`TableQrScanner`: camera via BarcodeDetector, or camera-app instructions). The
  token is kept per table in localStorage and attached by `apiRequest`. `/bill/[token]` redirects to the scan page on 403.
- **Mobile**: `qr-scan` goes to the new `table-verify` screen; the axios interceptor attaches the token; guest
  orders send the verified phone; `track-table` asks to scan again on 403.
- **Tests**: `TableGuestAccessIntegrationTest` (acceptance 1–10, rate limit, expiry/revocation, customer app);
  guest tests updated to verify first; web `features/tables/tableAccess.test.tsx`; mobile `src/tableAccess.test.ts`.

## QR phone check: request loop (2026-12-15, `feature/sc-qr-request-loop`) — **Done**

**Root cause.** The web API proxy (`/api/rm/[...path]`) forwarded only a fixed list of headers and dropped
`X-Table-Access`. After a successful phone check every guarded request reached the backend without the token and got
403. The scan page read that 403 as "access lost": it cleared the token, re-scanned and, on a free table with a saved
guest, verified again by itself, which looped until the per-IP limit answered 429 "Too many requests". The proxy
also did not pass the client IP, so every web guest shared one rate-limit bucket.

- Proxy forwards `x-table-access` (with `x-client-channel`, `x-setup-token`) and sets `X-Forwarded-For` (`lib/proxyHeaders.ts`).
- Scan page: automatic verify at most once; a 403 within 15 s of verifying stops with a message; re-checks never
  overlap; the submit is guarded by a ref, disabled with a spinner; one navigation.
- `TableAccessGate`: synchronous double-submit guard, number kept on network errors, clear 400/409/429/5xx/offline messages.
- `verifyTableAccess` is single-flight per table and phone. Mobile `table-verify` submits and navigates once.
- Backend: separate `table-access` rate-limit bucket (20/min, `Retry-After` on 429); a device that already holds a valid
  grant for the same table and number gets the same token back (no new grant).
- Tests: `tableAccess.test.tsx`, `scanLoop.test.tsx` (fails on the old page), `RateLimitFilterTest`,
  `TableGuestAccessIntegrationTest.repeatedCheckFromADeviceWithAccess_reusesItsGrant`.

## Settings > Access staff search (2026-12-15, `feature/sc-staff-access-search`) — **Done**

`GET /settings/access/staff?q&role&status&departmentId&access&page&size` (admin only, paged, size ≤ 100): name, first,
last, full name, employee number, email (account or employee record) and phone digits; filters role, account status,
department, access granted/none. Web `AccessSection` uses the shared `SearchBox`/`Pager`, keeps filters in the
address, has clear, empty, loading and error states, and edits access per row as before.
Tests: `SettingsStaffSearchIntegrationTest` (4), web `accessSearch.test.tsx` (8).

## Central notification system (2026-12-15, `feature/sc-notification-center`) — **Done** (document requests: no such feature yet)

One event-driven notification centre for every module (`core/notification/center`), reusing the STOMP broker and
the Expo push service.

- **V69 `user_notifications`**: recipient, type, module, category, priority, title, message, action label and URL,
  related record, event key, created/read/expiry, delivery status/attempts/error/next attempt.
  `UNIQUE (recipient_user_id, event_key)` makes every event idempotent per person.
- **Outbox**: `NotificationCenter.publish(Notice)` writes rows in the business transaction (rolled back with it) and
  delivers after commit: live event on `/topic/notifications.{userId}` (only that user may subscribe) and push when the
  category is switched on in Settings. Failures retry with backoff (1, 2, 4… min, 5 attempts) from a scheduled job that
  also picks up rows stranded as PENDING; expired rows are purged.
- **Recipients** (`NotificationRecipients`) come from real access: HR permissions with branch scope, store permissions
  with branch/store/department, floor staff of a branch, the record's own people. Active staff only, never customers,
  never the person who acted, one row per person whatever their roles. Employees without an account are skipped; once
  an account is linked, later notifications reach it.
- **Events**: interviews assigned/rescheduled/cancelled (new `PUT /hr/interviews/{id}/schedule`); leave awaiting
  decision/overdue/approved/rejected/cancelled; payroll released and salary paid (no amounts); training
  assigned/updated/request to review; timesheet released/awaiting approval; performance review assigned/released;
  schedule and shift events; requisition awaiting endorsement/approval (by approval mode), ready to issue, approved,
  rejected, completed; waybill awaiting signature, items ready for collection, signed copy uploaded/not accepted; store
  stock low/out (once a day per item); delivery awaiting confirmation and supplier delivery discrepancy; write-off
  awaiting approval; course release requested.
- **Approval modes**: Manager → admins/managers with approve rights in the branch, then the store's issuers
  ("Requisition Approved - Action Required"); Store → the branch's store approvers ("New Stock Requisition Awaiting
  Review"); None → only the store's issuers ("New Stock Requisition Received"), no approval notification.
- **API** (owner only, 404 otherwise): `GET /notifications?module&unread&page&size`, `GET /notifications/unread-count`,
  `GET /notifications/{id}`, `POST /notifications/{id}/read|unread`, `POST /notifications/read-all?module`.
- **Web**: bell with unread count in the staff header (live + 60 s poll), latest list, mark all read; `/notifications`
  history (module filter, unread only, grouped by day, detail by `?id=`, pages). Opening a notification marks it read
  and goes to its record; `FocusRecord` scrolls to and outlines `?focus=<id>` (`data-record-id` on the target rows).
  The target page's own permission check decides access. Only in-app links are followed.
- **Tests**: `NotificationCenterIntegrationTest` (idempotency, rollback, actor/customer/inactive, topic auth),
  `StoreNotificationIntegrationTest` (three approval modes, issue, rejection, inbox privacy and read state),
  assertions in recruitment, leave, payroll and course-dining tests; web `features/notifications/notifications.test.tsx`.
