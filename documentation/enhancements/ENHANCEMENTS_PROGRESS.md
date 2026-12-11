# Customer & Ordering Enhancements — Progress

Read `ENHANCEMENTS_ASSESSMENT.md` first (design + decisions). Integration branch: `feature/customer-enhancements`.

| # | Step | Branch | Status | Commits |
|---|---|---|---|---|
| 0 | Assessment & plan | feature/customer-enhancements | done | — |
| 1 | Phone normalisation + customer identity (M2 core) | feature/ce-customer-identity | done | d3bf6fb |
| 2 | Reservation codes (M1) | feature/ce-reservation-codes | done | 8dfa0db (full suite 412 green) |
| 3 | Tracking codes (M5) | feature/ce-order-tracking | done | 335a206 (merged; main merged in f4a2b41, fixes 60ebba3) |
| 4 | Promotions extension (M4) | feature/ce-promotions | done | 92920f7 (full suite 643 green; merged 1915548) |
| 5 | Deposits & cancellation fees (M3) | feature/ce-reservation-deposits | done | 89cdb93 backend (full suite 651 green) + UI commit |
| 6 | Cart persistence + POS drafts (M6) | feature/ce-cart-drafts | done | a8244f0 backend + a7fdb69 UI (full suite 653 green; merged f56d535) |
| 7 | Order editing + modal (M7) | feature/ce-order-editing | done | 7ec3ccd backend + 9540768 UI (full suite 658 green; merged ceedcdd) |
| 7b | Order edits reach the kitchen; modal per design | feature/ce-order-edit-kitchen | done | cff50fc backend + UI commit |
| 7c | Hardening: codes secret rotation, provider refund failures | feature/ce-hardening | done | 481d434 + refund commit |
| 8 | Regression pass + final deliverables (M9) | feature/customer-enhancements | done | [FINAL_REPORT.md](FINAL_REPORT.md) |

## Notes

### Environment
- Run the full backend suite in a separate worktree (`git worktree add <scratch>/baseline-wt <ref>`, then `mvn -o clean test`):
  the IDE's Java build rewrites `backend/target` mid-run and produces spurious `NoClassDefFoundError`s.
- Baseline before this work: 368 backend tests green. After step 1: 398 green.
- Web: 3 pre-existing failures in `src/features/guest.test.tsx`; `hr.test.tsx` "Employee form" is flaky.
  `(staff)/reservations/page.tsx` has a pre-existing `react-hooks/set-state-in-effect` lint error.
- Mobile `tsc` reports pre-existing missing modules (expo-device, expo-notifications, expo-location, react-native-maps).
- Docker engine was failing (HTTP 500) on 2026-12-10, so V33/V34 have NOT yet been applied to a real PostgreSQL.
  Verify by booting the jar against a temp postgres before merging to main.

### Step 1 — customer identity
- `PhoneNormalizer` (E.164, Ghana default); OTP, login, registration, profile and reservations use it.
- `POST /auth/otp/checkout` (+ `OtpPurpose.CHECKOUT`): guest checkout proves the phone and signs in or creates a passwordless CUSTOMER.
- `CustomerLinkService.claimGuestRecords` runs on verified sign-ins only (OTP login, checkout, verified registration, password login when `phone_verified_at` is set). Changing the profile phone clears `phone_verified_at`.
- Orders: `customer_name`, `customer_phone`, `channel` (POS/WEB/MOBILE/QR; customer apps send `X-Client-Channel`; the Next proxy forwards it).

### Step 2 — reservation codes
- Code `RSV-XXXXX-XXXXX` (50 bits, Crockford, `SecureCodes`); stored as HMAC (`manage_code_hash`) + AES-GCM copy (`manage_code_sealed`) for the signed-in owner. Non-secret `reference` `R-XXXXXX`.
- `POST /reservations/lookup` and `/lookup/cancel` (public, `codes` rate-limit bucket 20/min/IP, uniform 404). `POST /reservations/{id}/code/reissue` (staff).
- `POST /reservations/guest/lookup` and `/{id}/guest-cancel` now return 410.
- New statuses SEATED, COMPLETED, NO_SHOW; closed statuses cannot be reopened; cancels are audited (`RESERVATION_CANCELLED`).
- Clash check is a DB query under a table row lock (no more `findAll`).
- Notifications (SMS + WhatsApp + email if known) are sent after commit via `ReservationNotifier`.
- Web: code on confirmation, `/reserve/manage`, code in My account; staff page shows reference, all statuses and "Resend code". Mobile: code lookup/cancel, code shown on owner's cards.

### Step 3 — order tracking codes
- `TRK-XXXX-XXXX` (40 bits) on every PICKUP/DELIVERY order (`OrderTrackingService.assignCode`), HMAC + sealed copy (V56). `OrderResponse.trackingCode` for owner/staff.
- `POST /orders/public/track {code, accessToken?}`: progress, items, totals, payment status. No ids, names, address, pickup code or rider position unless `accessToken` is valid.
- `POST /orders/public/track/verify/request {code}` texts an `ORDER_TRACKING` OTP to the phone on the order; `POST /orders/public/track/verify {code, otp}` returns a 12-hour HMAC token bound to that order.
- `CustomerOrderProgress` maps the existing `OrderStatus` (+ paid flag) to customer steps; no new status machine. Delivery READY means "waiting for rider".
- All `/orders/public/track*` paths are in the `codes` rate-limit bucket.
- Web: tracking code on `/my-orders/[id]`, public `/track` page (polls every 15 s while active; token kept in sessionStorage), footer links. Mobile: tracking code and server progress on the order screen (existing STOMP topic + polling refresh).
- Orders placed before V56 have no tracking code.

### Merge with main (2026-12-10)
- `origin/main` was merged into `feature/customer-enhancements`. main already used V33–V53, so this work's migrations were renumbered: V33→**V54** customer identity, V34→**V55** reservation codes, V35→**V56** tracking codes. Step 4 onwards starts at V57.
- Conflicts resolved: reservation cancellation now also releases main's table hold (inside `markCancelled`); main's separate WhatsApp confirmation is dropped because `ReservationNotifier` already sends WhatsApp; `createOrderInternal` carries both main's QR guest name/phone + course-dining placement and this work's channel.
- Web Docker image (`web/Dockerfile`, Next `output: "standalone"`) and a `web` service in `docker-compose.yml` were added.

### Step 4 — promotions (extends `promo_codes`; menu offers untouched)
- V57: `promo_codes` gains `starts_at`, `per_customer_limit`, `channels` (POS/WEB/MOBILE/QR, null = all), `customer_specific`, `updated_at`, CHECKs; scope tables `promo_code_branches`, `promo_code_menu_items`, `promo_code_categories`, `promo_code_customers`; `promo_redemptions` (one per order, APPLIED/REVERSED) backfilled from existing orders; `orders.delivery_fee_waived`. Dry-run on the Docker Postgres: applies, backfills 7 existing promo orders (6 applied, 1 reversed).
- `PromoCodeRules` is the single, side-effect-free rule check used by both `/orders/quote` and order creation: window, global and per-customer limits, channel, branch, customer list, minimum, item/category scope (discount only on matching lines), `FREE_DELIVERY` (waives the delivery fee instead of discounting items, so service charge and tax stay correct; delivery orders only).
- Concurrency: the promo row is locked (`PESSIMISTIC_WRITE`) for the order transaction, so per-customer counts cannot be raced; the global limit keeps the conditional `UPDATE`. Tested with 4 parallel orders by one customer: exactly one redeems.
- Cancel/void before payment marks the redemption REVERSED and frees the use (per-customer and global).
- Customers are identified by account or E.164 phone (guest/POS orders). Customer-specific codes are chosen by phone number on the admin form.
- Endpoints: `GET /promotions/codes/{id}/redemptions`, `GET /promotions/codes/report?from&to` (ADMIN/MANAGER); `GET /promotions/codes/validate/{code}` now applies the same rules (optional `type`, `branchId`; staff checks skip customer rules until the order is placed); `POST /promotions/apply` (priced from client values) returns **410**. Create/update/status are audited (`PROMO_CODE_CHANGED`).
- Quotes now carry the order channel (`X-Client-Channel`), and `deliveryFeeWaived` is on quotes and orders.
- Web: admin promo form gains a Rules section (start, per-customer limit, channels, branches, dishes/categories, named customers), rule chips and usage on each code, and a usage report. Checkout/order pages show waived delivery. Mobile: free-delivery wording and waived-delivery row.

### Step 5 — reservation deposits and cancellation / no-show fees
- V58: `reservation_payment_settings` (default row with no branch, optional per-branch rows; deposits start **off**), reservation columns `deposit_required`, `deposit_status`, `payment_due_by`; `payments.order_id` becomes nullable with `payments.reservation_id` and a CHECK that exactly one is set; append-only `reservation_ledger` (unique DEPOSIT_RECEIVED per payment, so webhook replays cannot double count); `reservation_deposit_applications` (unique per reservation). Dry-run on the Docker Postgres together with V57: applies.
- Deposits are ordinary payments (same provider, webhooks, reconciliation job, refunds, cash drawers). The payment module tells the reservation module about status changes through `ReservationDepositPayments`; deposit payments skip all order logic (realtime, loyalty, receipts) and customers cannot open them via `/payments/{id}`.
- Sales stay clean: deposits have no order, so sales, tips, analytics and HR revenue (which join orders) do not count them; the financial refund endpoint refuses them (refund from the reservation) and the reconciliation refund list leaves them out. Cash deposits do count in the drawer that took them.
- New status `PENDING_PAYMENT` (REQUIRED mode): holds the slot (clash check) until `payment_due_by` (hold minutes, never past the booking); the job releases unpaid bookings every minute (`via = PAYMENT_TIMEOUT`, open payments voided). Money arriving after release or cancellation is refunded at once.
- Cancellation: free window → full refund (or kept, if the policy says deposits are non-refundable); later → late fee (fixed or % of deposit), rest refunded; no-show → no-show fee. A fee above the deposit is waived or recorded as owed (`FEE_OUTSTANDING`). Staff can cancel or mark no-show with `waiveFees`. Guests see the exact cost before cancelling (`deposit.ifCancelledNow`).
- Taking a deposit off a bill: `POST /orders/{orderId}/reservation-deposit {reservation: "R-XXXXXX" or code}` records a `RESERVATION_DEPOSIT` payment on the order for min(held, still owed), so all "is it paid" logic, receipts and reports work unchanged; any surplus is refunded. Once per reservation (unique key + unique row). That payment cannot be refunded on its own.
- Cash refunds need a staff member (out of their drawer): when a guest cancels a cash-paid booking online the money stays held and shows as "refund due"; staff use `POST /reservations/{id}/deposit/refund`.
- Endpoints: public `GET /reservations/deposit-policy?tableId&partySize`, `POST /reservations/lookup/deposit/pay` (MoMo/card), `POST /reservations/lookup/deposit/verify` (rate limited with the code endpoints); staff `POST /reservations/{id}/deposit/pay` (cash or online; owners online only), `GET /reservations/{id}/deposit` (view + ledger), `POST /reservations/{id}/deposit/refund` (ADMIN/MANAGER), `GET|PUT /reservations/payment-settings[?branchId]`, `GET /reservations/deposits/report?from&to` (ADMIN/MANAGER). Settings changes and deposit events are audited (`RESERVATION_DEPOSIT_CHANGED`).
- Notifications: deposit due (with pay-by time), received, and settled (refunded/kept).
- Web: booking form shows the deposit and policy before booking; confirmation and Manage booking let the guest pay (MoMo/card) and check; cancel dialog states the cost. Staff reservations list shows deposit state, takes cash deposits, "cancel, refund all", ledger and refund of held money. Payments page: "Guest paid a reservation deposit?" to take it off the bill. Admin: policy form (default or per branch) and deposit report. Mobile: deposit status, pay by MoMo/card, cost shown before cancelling.
- Limits: a provider refund failure makes the cancellation fail (retry); fees owed above the deposit are recorded, not collected; deposits are not split across several bills.

### Step 6 — carts and POS drafts
- V59: `customer_carts` (one row per customer, JSON payload, `version`) and `pos_drafts` (branch, creator, label, JSON payload, item count, `version`). Dry-run on the Docker Postgres with V57–V58: applies.
- Payloads are stored as-is (JSON object, 32 KB cart / 64 KB draft) and never priced from; orders are always re-priced by the server. Drafts never create orders, payments or stock movements.
- Endpoints: `GET|PUT|DELETE /cart` (CUSTOMER; PUT takes the version last seen, 409 if another device saved since); `GET|POST /pos/drafts`, `GET|PUT|DELETE /pos/drafts/{id}` (ADMIN/MANAGER/CASHIER; shared within the branch; PUT is versioned, 409 on a stale copy; at most 50 per branch).
- Web storefront: checkout choices (pickup/delivery, zone, address choice, notes, applied promo, tip, payment method; no phone or card details) are kept with the cart lines in `localStorage`, so they survive navigation and reloads. `CartSync` (site layout) mirrors cart + choices to `/cart` for signed-in customers: a cart changed on this device is kept and saved on sign-in, otherwise the saved one is loaded; each change is saved shortly after with the version, and if another device saved first its cart is loaded instead of overwritten. The checkout re-quotes as before; a dead promo shows the server's message and is dropped, and a price change since items were added is pointed out.
- POS: the open ticket autosaves to `sessionStorage` (restored after reload or navigation). "Park" saves it as a draft for the branch (named after the table by default); "Parked" lists drafts from all tills to resume or delete; resuming replaces the open ticket only after confirmation; placing the order (or sending courses) deletes the draft. A stale copy (changed on another till) is refused with a clear message.
- Mobile: the pickup/delivery cart is kept in AsyncStorage and synced to `/cart` with the same rules and the website's line format (website checkout choices are passed through untouched). Table (QR) orders are tied to the visit and are not saved or shared.

### Step 7 — editing a placed order
- V60: `orders.edit_version` (bumped by each edit) and `order_modifications` (one row per edit: actor, approver, reason, before/after JSON snapshots of lines and totals, totals, refunded amount; unique per order + version). Dry-run on the Docker Postgres: applies.
- Endpoints (ADMIN/MANAGER/CASHIER, branch-scoped like other order endpoints): `POST /orders/{id}/items/preview` (same work in a rolled-back transaction, so the preview equals the save), `PUT /orders/{id}/items`, `GET /orders/{id}/modifications`. The request is the whole list of lines plus the `version` it was made against; a stale version gets 409.
- Rules: pending, confirmed or preparing orders only; not voided, course (dining) or group orders, nor split bills. Existing lines keep the price they were sold at (quantity and notes can change; to change options, remove and re-add); new lines are priced at today's menu price with validated modifiers. Cashiers need a manager PIN (VOID or REFUND override) for orders being prepared, for taking items off once the order is past pending, and for any refund.
- Money: re-priced with the same code as a new order (offers, promo code re-checked on the same redemption row, loyalty points, service charge, taxes, delivery fee). If the promo no longer applies the edit is refused with 409 until "remove promo" is chosen. Stock moves by the difference only (`InventoryService.adjustForEdit`, insufficient stock blocks). Overpayment is refunded through `PaymentService.refund` from the newest payments (never from a reservation deposit); underpayment becomes the balance due. Audit `ORDER_MODIFIED`; realtime order update.
- Web: "Edit order" on the staff order page opens a wide modal (stacks on phones): order info, lines with quantity/notes/remove, menu search to add dishes with an option picker, reason, server-priced summary (new total, paid, refund, still to pay), remove-promo switch and manager PIN when needed; a stale copy offers a reload. The page lists past changes with before/after.

### Step 7b — order edits reach the kitchen; modal completed to the design
- Realtime event `ORDER_UPDATED` (topics `orders.status`, `orders.{id}`, table topic) instead of a fake status change; the KDS, dining board and customer screens reload on it.
- `OrderChangeSummary` turns the before/after snapshots into kitchen wording ("Jollof 1→2 · +1 Juice · removed Kelewele · promo BIG5 removed"). It is on `GET /orders/{id}/modifications` (`summary`), on KDS cards (`editVersion`, `changedAt`, `changeSummary`, shown as an "Updated" banner even in compact view) and on kitchen tickets (ESC/POS and browser print: "** UPDATED ORDER **" + the change).
- After an edit of a confirmed or preparing order, the order page offers "Send to kitchen printer" / "Print here".
- Modal: dish images, Fulfilment section (type, table, pickup time and code, delivery address and ETA, contact, order note; read-only: changing how the order is served means cancel and re-order), placed time and channel; two columns from 1024 px, stacked below.

### Step 7c — hardening
- Codes secret: `app.codes.secret` (`CODES_SECRET`, defaults to the JWT secret, so nothing changes for existing data) and `app.codes.previous-secrets` (`CODES_PREVIOUS_SECRETS`). `SecureCodes` hashes and encrypts with the current secret and accepts previous ones for lookups, decryption and tracking tokens; a reservation or order found under an old secret is re-stored under the current one when the request writes (e.g. cancel). To rotate the JWT secret safely, first set `CODES_SECRET` to its current value.
- Provider refund failures: `PaymentService.refund` throws `ProviderRefundException` (502, declared no-rollback, raised before anything is written) when the provider rejects or cannot be reached. Deposit settlement (cancel, no-show, money arriving for a closed booking, deposit larger than the bill) catches it, leaves that money held and audits "refund failed" — the booking shows "refund due". Staff "refund" (`POST /reservations/{id}/deposit/refund`) still returns the provider's error so they can retry later.
