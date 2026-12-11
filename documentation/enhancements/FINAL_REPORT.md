# Customer & ordering enhancements — final report

Branch: `feature/customer-enhancements` (one `feature/ce-*` branch per step, merged `--no-ff`). Not merged to `main`.
Detailed notes per step: [ENHANCEMENTS_PROGRESS.md](ENHANCEMENTS_PROGRESS.md).

## 1. Summary

| Module | What was built |
|---|---|
| M1 Reservation codes | Secret manage code `RSV-XXXXX-XXXXX` (stored as HMAC + sealed copy for the owner) and public reference `R-XXXXXX`. Guests look up and cancel with the code; staff can reissue. Phone-only guest lookup/cancel retired (410). New statuses SEATED, COMPLETED, NO_SHOW; clash check under a row lock. |
| M2 Customer identity | E.164 phone normalisation everywhere; guest checkout proves the phone by OTP and signs in or creates a passwordless customer; guest records are linked on verified sign-in only. Orders carry customer name, phone and channel (POS/WEB/MOBILE/QR). |
| M3 Deposits & fees | Per-branch deposit policy (off by default): none / optional / required, fixed or per guest; payment deadline holds the slot (PENDING_PAYMENT) and releases it unpaid. Late-cancellation and no-show fees settled from the deposit with an append-only ledger. Deposit can be taken off the final bill. Deposits are ordinary payments (same provider, webhooks, refunds) but never count as sales. |
| M4 Promotions | Existing promo codes extended: start date, per-customer limit, channels, branches, dishes/categories, named customers, free delivery. One rule engine used by quote and order; promo row locked during the order; redemptions recorded and reversed on cancel/void; usage report. |
| M5 Tracking codes | `TRK-XXXX-XXXX` on every pickup/delivery order. Public tracking page shows progress, items and totals; personal details only after an SMS code to the phone on the order. |
| M6 Carts & drafts | Customer carts saved on the server and synced between web and mobile (versioned, last device wins without overwriting). Website checkout choices survive reloads. POS ticket autosaves; tickets can be parked and resumed on any till of the branch. |
| M7 Edit Order | Staff edit the items of a placed order (pending/confirmed; preparing with a manager). Server re-prices with the order code path, moves stock by the difference, refunds overpayment or leaves a balance, versioned against concurrent edits, full before/after history. Web modal with server-priced preview, dish images and fulfilment details. The kitchen is told what changed: "Updated" banner on the KDS card, marked kitchen tickets, reprint prompt. |
| M8 Standards | Flyway migrations V54–V60 (additive; dry-run on PostgreSQL), transactions and row locks on every money path, audit actions, no prices trusted from clients, no fees or promos hard-coded. |
| M9 Tests | Integration tests per module; full suites below. |

## 2. Non-negotiables — how they were met

- **No broken features / no duplicates**: promo codes extended rather than a new promotions table; deposits reuse `payments`; order edit reuses `OrderPricingService`, `InventoryService` and `PaymentService.refund`. Full backend suite green after every step.
- **No hard-coded fees or promos**: deposit and fee policy in `reservation_payment_settings`; promo rules in `promo_codes` and its scope tables.
- **Server is the source of truth for money**: quotes, orders, edits and deposits are priced by the backend; `POST /promotions/apply` (client-priced) returns 410; edit preview runs the real edit in a rolled-back transaction.
- **No sensitive data exposed**: codes are stored hashed (HMAC) with an encrypted copy for the owner only; public lookups return uniform 404s, are rate limited, and hide names, addresses and phone numbers (masked) unless the phone is verified.
- **Transactions and audit for money**: row locks on promo codes, reservations, orders and carts; unique constraints stop double counting of webhooks and double deposit use; audit actions `PROMO_CODE_CHANGED`, `RESERVATION_CANCELLED`, `RESERVATION_DEPOSIT_CHANGED`, `ORDER_MODIFIED`.

## 3. Migrations

| Version | Content |
|---|---|
| V54 `customer_identity` | Phone normalisation backfill, `phone_verified_at`, order `customer_name`, `customer_phone`, `channel`. |
| V55 `reservation_codes` | `reference`, `manage_code_hash`, `manage_code_sealed`; new statuses. |
| V56 `order_tracking_codes` | `tracking_code_hash`, `tracking_code_sealed` on orders. |
| V57 `promo_code_rules` | Promo rule columns and CHECKs, scope tables (branches, menu items, categories, customers), `promo_redemptions` (backfilled), `orders.delivery_fee_waived`. |
| V58 `reservation_deposits` | `reservation_payment_settings`, reservation deposit columns, `payments.reservation_id` (order now optional, CHECK one owner), `reservation_ledger`, `reservation_deposit_applications`. |
| V59 `cart_and_pos_drafts` | `customer_carts`, `pos_drafts`. |
| V60 `order_modifications` | `orders.edit_version`, `order_modifications`. |

All are additive. V57–V60 were dry-run (`BEGIN … ROLLBACK`) and then applied on the Docker PostgreSQL (Flyway at 60). Database backups taken before V54, V57 and V60.

## 4. Endpoints

New or changed (roles in brackets; "public" endpoints are rate limited in the `codes` bucket where they take a code).

**Identity**
- `POST /auth/otp/checkout` (public) — verify phone at checkout; signs in or creates a customer.

**Reservations**
- `POST /reservations/lookup`, `POST /reservations/lookup/cancel` (public, code).
- `POST /reservations/{id}/code/reissue` (staff).
- `POST /reservations/guest/lookup`, `POST /reservations/{id}/guest-cancel` → **410**.
- `GET /reservations/deposit-policy?tableId&partySize` (public).
- `POST /reservations/lookup/deposit/pay`, `POST /reservations/lookup/deposit/verify` (public, code).
- `POST /reservations/{id}/deposit/pay` (staff, owner online only), `GET /reservations/{id}/deposit` (staff/owner), `POST /reservations/{id}/deposit/refund` (ADMIN/MANAGER).
- `GET|PUT /reservations/payment-settings[?branchId]`, `GET /reservations/deposits/report?from&to` (ADMIN/MANAGER).
- `PATCH /reservations/{id}/status` accepts `waiveFees`.

**Orders**
- `POST /orders/public/track`, `POST /orders/public/track/verify/request`, `POST /orders/public/track/verify` (public).
- `POST /orders/{orderId}/reservation-deposit` (staff) — use a deposit on the bill.
- `POST /orders/{id}/items/preview`, `PUT /orders/{id}/items`, `GET /orders/{id}/modifications` (ADMIN/MANAGER/CASHIER).
- `GET /orders/{id}/modifications` entries carry a `summary`; KDS cards carry `editVersion`, `changedAt`, `changeSummary`; realtime event `ORDER_UPDATED`.
- Order responses gain `trackingCode`, `channel`, `customerName`, `customerPhone`, `deliveryFeeWaived`, `editVersion`.

**Promotions**
- `GET /promotions/codes/{id}/redemptions`, `GET /promotions/codes/report?from&to` (ADMIN/MANAGER).
- `GET /promotions/codes/validate/{code}` applies the full rules; `POST /promotions/apply` → **410**.

**Carts and drafts**
- `GET|PUT|DELETE /cart` (CUSTOMER, versioned).
- `GET|POST /pos/drafts`, `GET|PUT|DELETE /pos/drafts/{id}` (ADMIN/MANAGER/CASHIER, branch-scoped, versioned).

## 5. Configuration

| Key | Default | Purpose |
|---|---|---|
| `app.rate-limit.code-lookup-requests` / `RATE_LIMIT_CODE_LOOKUP_REQUESTS` | 20 | Requests per window per IP for code lookups and tracking. |
| `app.rate-limit.code-lookup-window-seconds` / `RATE_LIMIT_CODE_LOOKUP_WINDOW_SECONDS` | 60 | Window for the above. |
| `app.codes.secret` / `CODES_SECRET` | (JWT secret) | Key for reservation and tracking codes and tracking tokens. Set it to the current JWT secret before rotating the JWT secret. |
| `app.codes.previous-secrets` / `CODES_PREVIOUS_SECRETS` | — | Comma-separated earlier codes secrets: codes made with them still work and are re-stored under the current secret when used. |
| `app.public-web-url` | `http://localhost:3000` | Links in reservation messages. |
| `app.venue-name`, `app.timezone` | Restaurant, Africa/Accra | Wording and times in messages. |
| Header `X-Client-Channel` | — | Sent by the web and mobile apps (and forwarded by the Next proxy) so orders and promo rules know the channel. |

Deposit and fee policy is data, not configuration: admin → Reservation deposits (default row plus optional per-branch rows; mode starts at NONE). Code hashing and sealing keys are derived from `app.codes.secret` (the JWT secret when unset).

## 6. Test results (2026-12-10)

| Suite | Result |
|---|---|
| Backend (`mvn clean test`, H2) | **658 run, 0 failures, 0 errors** (baseline before this work: 368) |
| Web (`vitest run`) | **159 passed** (27 files) |
| Web `tsc --noEmit` | clean |
| Mobile (`vitest run`) | **54 passed** (8 files) |
| Docker | backend healthy, Flyway 60, web on :3001 returns 200 |

Known items that were already present before this work: 11 web lint errors of the rule `react-hooks/set-state-in-effect` in older pages (admin, audit, dashboard, delivery, reservations, table bill, bill, CancelOrderModal, EditTableModal, SessionProvider); mobile `tsc` missing native module types (expo-device, expo-notifications, expo-location, react-native-maps). Two web tests (HR employee form, pickup lookup) are timing-sensitive and can fail when the machine is busy; they pass when run alone.

## 7. Limitations and follow-ups

- **Reservations**: fees above the deposit are recorded as owed, not collected; a deposit is applied to one bill only. If the payment provider refuses a deposit refund, the cancellation (or no-show, or bill) still goes through and the money shows as "refund due" for staff to retry; it is not retried automatically.
- **Tracking**: orders placed before V56 have no tracking code.
- **Promotions**: menu offers (automatic deals) are unchanged and separate from promo codes.
- **Carts**: table (QR) carts are tied to the visit and are not synced; carts store lines only, prices are always re-quoted.
- **Order editing**: not available for course (dining) orders, group orders or split bills; changing a dish's options means removing and re-adding it; an overpayment covered by a reservation deposit is not refunded automatically (the edit is refused with an explanation). Customers cannot edit their own orders.
- **Rollout**: the branch has not been merged to `main`; merge `main` in again before release if it has moved, and re-run the suite.
