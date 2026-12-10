# Customer & Ordering Enhancements — Progress

Read `ENHANCEMENTS_ASSESSMENT.md` first (design + decisions). Integration branch: `feature/customer-enhancements`.

| # | Step | Branch | Status | Commits |
|---|---|---|---|---|
| 0 | Assessment & plan | feature/customer-enhancements | done | — |
| 1 | Phone normalisation + customer identity (M2 core) | feature/ce-customer-identity | done | d3bf6fb |
| 2 | Reservation codes (M1) | feature/ce-reservation-codes | done | 8dfa0db (full suite 412 green) |
| 3 | Tracking codes (M5) | feature/ce-order-tracking | done | (this commit) |
| 4 | Promotions extension (M4) | feature/ce-promotions | todo | |
| 5 | Deposits & cancellation fees (M3) | feature/ce-reservation-deposits | todo | |
| 6 | Cart persistence + POS drafts (M6) | feature/ce-cart-drafts | todo | |
| 7 | Order editing + modal (M7) | feature/ce-order-editing | todo | |
| 8 | Regression pass + final deliverables (M9) | feature/customer-enhancements | todo | |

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
