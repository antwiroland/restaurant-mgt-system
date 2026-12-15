# Customer & Ordering Enhancements — Phase 1 Assessment

Date: 2026-12-10. Scope: the 9-module enhancement brief (reservation codes, customer identity sync,
reservation deposits/fees, promo codes, tracking codes, cart/draft persistence, Edit Order modal,
schema, tests). This document records **what already exists**, **the gap**, and **the proposed design**
for each module, so nothing is rebuilt or duplicated.

Latest migration on the HR line is `V32__hr_leave.sql`; `main` stops at `V26`. New migrations start at **V33**.

---

## 1. What already exists (reuse, do not rebuild)

| Area | Existing code | Notes |
|---|---|---|
| Reservations | `reservation/*`, table `reservations` (V2) | Statuses `PENDING/CONFIRMED/CANCELLED`. Has `customer_user_id`, `customer_phone`. Guest lookup **by phone** (`POST /reservations/guest/lookup`) and guest cancel by id+phone. Conflict check loads *all* reservations into memory. No audit on cancel. Phone stored unnormalised. |
| Customer identity | `users` (role CUSTOMER), `phone_verified_at`, OTP (`auth/otp`, purposes `REGISTER`, `LOGIN`), `PhoneNumbers.toInternational` | A verified phone already gates registration/login. No separate "customer" table — **the `users` row is the customer record**. |
| Web storefront | `web/src/app/(site)/*`: explore, cart, reserve, my-orders, my-account | Pickup/delivery checkout **requires a CUSTOMER login** (`createOrder` via `authenticatedFetch`). Guest checkout for pickup/delivery does not exist. |
| Web cart | `web/src/lib/cart.ts` | Lines (items, qty, modifiers, notes) already in `localStorage` (`web-cart-v1`). Checkout form state (type, zone, address, notes, promo, tip) is plain `useState` and is lost on navigation. |
| POS | `web/src/app/(staff)/pos/page.tsx` (1 052 lines), `features/pos/cart.ts` | Ticket is in-memory `useState` — **lost on any navigation**. No drafts. |
| Promo codes | `promo_codes` (V7), `PromoCodeManagementService/Controller`, `OrderPricingService.applyDiscounts` | Admin CRUD + activate exists. Types `PERCENTAGE/FLAT`. Atomic `consumeUsage` UPDATE already guards the global usage limit. Missing: start date, per-customer limits, branch/channel/product/category scoping, free-delivery, redemption ledger, reporting. `POST /promotions/apply` trusts client-sent discount values (unused by apps — to deprecate). |
| Order tracking | `pickup_code` on orders (PICKUP only), `/orders/public/status` board, table-token tracking, `my-orders/[id]` (logged-in) | No public tracking by code for pickup/delivery. |
| Realtime | STOMP `/ws`, `OrderRealtimePublisher`; mobile `src/realtime` | Reuse for tracking refresh. |
| Payments | `payments` (V4): `order_id NOT NULL`, Paystack, idempotency key, webhook, reconciliation job, `payment_refunds` (V9), splits (V14) | A deposit cannot be paid today without an order. |
| Billing | `billing_settings`, tax lines, service charge, tips | Order totals computed server-side (`OrderPricingService`, `recalculateTotal`). |
| Audit | `AuditService.log(actor, AuditAction, entityType, entityId, metadata, ip)` | Reuse; add new `AuditAction` values. |
| Rate limiting | `RateLimitFilter` path-based `LimitSpec` | Add the new public paths. |
| Mobile | `(tabs)/orders`, `order/[id]`, `reservation.tsx`, cart store (Zustand), checkout with promo | Order/reservation history via `/orders` and `/reservations/mine` keyed on `customer_user_id`. |

### Material gaps found

1. **There is no Edit Order modal and no order-editing API.** Staff can view an order (`(staff)/orders/[id]`),
   change status, cancel, set tip and print — but items cannot be added/removed/changed after creation.
   Module 7 is therefore a **new feature** (backend item-edit endpoint + modal), not a redesign.
2. **Guest pickup/delivery checkout does not exist on web**; Module 2's guest flow is new.
3. **Current guest reservation lookup is enumerable** (phone-only, no rate limit, returns PII). Module 1 replaces it.
4. **Payments cannot exist without an order**, which deposits need.

---

## 2. Proposed design per module

### Module 1 — Reservation management codes
- Column `reservations.manage_code_hash` (SHA-256, unique) + `reservations.code_hint` (last 2 chars, for staff support only).
  Store **only the hash**; the plaintext code is shown once at creation and sent by SMS/WhatsApp/email.
- Code: 10 chars from Crockford base32 (no I/L/O/U), `SecureRandom`, formatted `RSV-XXXXX-XXXXX`;
  ~50 bits of entropy. Normalised to upper-case, separators stripped, before hashing → case-insensitive.
  Retry on unique-constraint collision.
- Public API (rate-limited, uniform 404 for unknown/garbled codes, no internal IDs in the response — a public
  `reference` is returned instead):
  - `POST /reservations/lookup {code}` → reservation view (date/time, guests, table label, status, deposit, cancellation quote).
  - `POST /reservations/lookup/cancel {code, reason?}` → cancels, applies fee policy, audit-logs.
- Old `POST /reservations/guest/lookup` and `/{id}/guest-cancel` (phone-based): **deprecate** — keep compiled,
  return `410 Gone` so old app builds get a clear message. (Decision point Q3.)
- Add statuses `NO_SHOW`, `SEATED`, `COMPLETED` to `ReservationStatus` (needed for the no-show policy and deposit
  application). Cancelling a `CANCELLED/NO_SHOW/COMPLETED` or past reservation → 409.
- Replace the in-memory conflict scan with a repository query.

### Module 2 — One customer identity across web & mobile
- Canonical phone = **E.164** via a new `PhoneNormalizer` (Ghana: `024…`/`24…`/`+233…`/`00233…` → `+23324…`;
  validates GH mobile prefixes; other countries accepted if they parse as `+<digits>`). Migration backfills
  `users.phone`, `reservations.customer_phone` into E.164 where unambiguous (`V33`).
- Orders gain `customer_phone` + `customer_name` (snapshot, like reservations).
- **Linking rule (security):** a web order/reservation is attached to `users.id` only when the phone has been
  proven by OTP in that checkout (new `OtpPurpose.CHECKOUT`) or the customer is logged in. Unverified guest
  records keep `customer_user_id = NULL` and are *claimed* later: when a customer verifies that phone (register
  or OTP login), a `CustomerLinkService` attaches their unclaimed **verified-in-checkout** records. Records placed
  with an unverified phone are never auto-attached — entering someone's number never reveals their history.
- No new "customers" table: the `users` CUSTOMER row stays the single identity. A guest who OTP-verifies at checkout
  but has no account gets a lightweight CUSTOMER `users` row (no password; logs in later by OTP) — reusing the
  existing passwordless-login path.
- Mobile: history comes for free once `customer_user_id` is set; add tracking code, reservation code hint,
  payments list and Active/Completed/Cancelled filters on the profile.

### Module 3 — Reservation deposits & cancellation fees
- `reservation_payment_settings` (one row per branch, nullable branch = default): `payment_mode`
  (`NONE/OPTIONAL/REQUIRED`), `deposit_type` (`FIXED/PER_GUEST`), `deposit_amount`, `deposit_deductible`,
  `free_cancel_window_mins`, `refund_deposit_within_window`, `late_cancel_fee_type/amount`, `no_show_fee_type/amount`,
  `shortfall_policy` (`WAIVE/RECORD_OUTSTANDING`). Admin UI under Restaurant settings.
- Payments: make `payments.order_id` nullable, add `payments.reservation_id`, with a CHECK that exactly one is set.
  Reuses Paystack, webhooks, idempotency and reconciliation — no second payment system.
- Reservation flow: `REQUIRED` → reservation held as `PENDING_PAYMENT` (new status) with a short hold
  (15 min, then auto-released by `TableReservationJob`); confirmed by the payment webhook.
- `reservation_ledger` (append-only): `DEPOSIT_RECEIVED`, `DEPOSIT_APPLIED`, `DEPOSIT_REFUNDED`,
  `FEE_RETAINED`, `FEE_OUTSTANDING`, `FEE_WAIVED`. Balances derived from it.
- Deposit to bill: staff (or seating flow) links reservation → dine-in order. `reservation_deposit_applications`
  with `UNIQUE(reservation_id)` guarantees single use; the order's settlement maths treats it as a **credit**, not a
  payment row, so no duplicate payment transaction and no double-counted revenue. Shown on bill/receipt as
  "Reservation deposit −GHS 100".
- Cancellation: inside window → refund per settings (Paystack refund via existing `payment_refunds`); outside →
  fee retained from deposit, balance refunded; deposit < fee → shortfall per `shortfall_policy`. No-show job applies
  no-show fee after reservation end + grace.

### Module 4 — Promotions (extend existing `promo_codes`, no new promo system)
- Add columns: `starts_at`, `per_customer_limit`, `channels` (WEB/MOBILE/POS set), `branch scope`, `audience`
  (`GENERAL/CUSTOMER_SPECIFIC`), discount type `FREE_DELIVERY`, `scope` (`ORDER/ITEMS`). Join tables
  `promo_code_branches`, `promo_code_menu_items`, `promo_code_categories`, `promo_code_customers`.
- `promo_redemptions(order_id UNIQUE, promo_code_id, customer_user_id, customer_phone, discount, status)`;
  released (`status=REVERSED`, usage_count decremented) when an order is cancelled/voided before payment.
- Concurrency: keep the conditional `UPDATE … WHERE usage_count < usage_limit`; per-customer limit enforced with
  `SELECT … FOR UPDATE` on the promo row inside the order transaction.
- Order needs a `channel` (`WEB/MOBILE/POS/QR`) column — set by the server from the endpoint/role/header.
- Remove trust in `POST /promotions/apply` (deprecate; it computes from client-sent values).
- Reporting: promo redemptions + discount totals in the financial report.

### Module 5 — Tracking codes
- `orders.tracking_code` (unique, e.g. `TRK-7KQ4-M2XD`, 40 bits) for PICKUP/DELIVERY, generated at creation.
  Existing `pickup_code` stays (handover code at the counter).
- `GET /orders/public/track/{code}` → non-sensitive view (status timeline, type, items, totals, payment status, ETA).
  Name/phone/address/rider location only after `POST /orders/public/track/{code}/verify` with the order's
  **verification secret** (last 4 digits of the phone *plus* OTP to that phone — Q4) returning a short-lived token.
- Customer-facing status mapping in one place (`CustomerOrderStatus`), from the existing `OrderStatus` + payment
  status; no new status machine.
- Realtime: publish to `/topic/track/{trackingCodeHash}`; web tracking page and mobile order page subscribe,
  falling back to 15 s polling.

### Module 6 — Cart & POS draft persistence
- Web: extend `lib/cart.ts` storage to a versioned `{lines, checkout:{type, branchId, zoneId, address, notes, promo, tip, name, phone}}`;
  for logged-in customers mirror to `customer_carts` (server, one row per user, optimistic `version`).
  On restore, re-quote: price changes and dead promos are surfaced, never silently accepted.
- POS: `pos_drafts` table (id, branch, cashier, label, payload JSONB, version, timestamps) + endpoints;
  local autosave (`sessionStorage`) of the active ticket for instant restore, server drafts for "park/resume" and
  multiple tickets. Draft → order goes through the normal `POST /orders` (full re-pricing & stock checks).
  Drafts never create orders, payments or stock movements.

### Module 7 — Order editing (new) + modal
- Backend: `PUT /orders/{id}/items` (full item list diff) with optimistic `version` on orders; allowed for
  `PENDING/CONFIRMED` (and `PREPARING` for MANAGER/ADMIN); stock re-validated; totals recomputed by
  `OrderPricingService`; promo re-validated. If the order is paid and the total changes: increase → outstanding
  balance; decrease → refund via existing refund workflow (requires manager override PIN for CASHIER).
- `order_modifications` audit table (before/after JSON snapshot, actor, reason) + audit log entry.
- Web modal: sections Order info / Items (image, modifiers, qty stepper, remove, add product, notes) /
  Fulfilment / Financial summary (server-quoted) / Actions; responsive (2-column ≥1024 px, stacked on tablet).

---

## 3. Migrations (planned)

| Version | Content |
|---|---|
| V33 | Phone normalisation backfill; `orders.customer_phone/name/channel/tracking_code/version`; `OtpPurpose` CHECKOUT (if enum-checked) |
| V34 | Reservation codes, new statuses, indexes |
| V35 | `reservation_payment_settings`, `payments.reservation_id` + nullable `order_id` + CHECK, `reservation_ledger`, `reservation_deposit_applications` |
| V36 | Promo extensions + join tables + `promo_redemptions` |
| V37 | `customer_carts`, `pos_drafts` |
| V38 | `order_modifications` |

## 4. Delivery plan

Work is too large for one pass; build module by module, each on its own branch, merged into an integration
branch, each with backend tests + web/mobile UI + doc update, in this order (dependencies first):

1. Phone normalisation + customer identity/linking (M2 core) — everything else keys off it
2. Reservation codes (M1)
3. Tracking codes + public tracking (M5)
4. Promotions extension (M4)
5. Deposits & cancellation fees (M3)
6. Cart persistence + POS drafts (M6)
7. Order editing + modal (M7)
8. End-to-end/regression pass + final deliverables (M9)

Progress is recorded in `ENHANCEMENTS_PROGRESS.md`.

## 5. Decisions (2026-12-10)

- Base: integration branch `feature/customer-enhancements`, cut from `feature/hr-leave-management` (migrations continue at V33). One sub-branch per module, merged `--no-ff`.
- Module 7: build order editing (backend + modal) as a new feature.
- Phone-based guest reservation lookup/cancel endpoints: retired with `410 Gone` once codes ship.
- Delivery: module by module without pausing; check in only on blocking decisions.
