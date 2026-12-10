# API Endpoints

All requests are proxied through `/api/rm` → backend at `http://localhost:8080`.
🔓 = public (no auth required) · 🔒 = requires `Authorization: Bearer <accessToken>`

---

## Authentication

| Method | Path | Description |
|--------|------|-------------|
| `POST` | `/auth/register` | 🔓 Register a new user |
| `POST` | `/auth/login` | 🔓 Login and receive access + refresh tokens |
| `POST` | `/auth/refresh` | 🔓 Exchange a refresh token for a new access token |
| `POST` | `/auth/logout` | 🔒 Logout (invalidates refresh token) |
| `POST` | `/auth/pin/verify` | 🔒 Verify manager PIN and receive an override token |

**Login request:** `{ phone, password }`
**Register request:** `{ name, phone, email?, password }`
**Refresh request:** `{ refreshToken }`
**PIN verify request:** `{ pin, actionType: "DISCOUNT" | "VOID" | "REFUND" }`

---

## Users

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/users` | 🔒 List all users |
| `PATCH` | `/users/{userId}/role` | 🔒 Assign role (and optional branch) to a user |
| `POST` | `/users/{userId}/pin` | 🔒 Set a user's PIN |

**Assign role request:** `{ role: "ADMIN" | "MANAGER" | "CASHIER" | "CUSTOMER", branchId? }`
**Set PIN request:** `{ pin }`

---

## Menu

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/menu/categories` | 🔓 List all menu categories |
| `POST` | `/menu/categories` | 🔒 Create a category |
| `PUT` | `/menu/categories/{id}` | 🔒 Update a category |
| `DELETE` | `/menu/categories/{id}` | 🔒 Delete a category |
| `GET` | `/menu/items` | 🔓 List all menu items |
| `POST` | `/menu/items` | 🔒 Create a menu item |
| `PUT` | `/menu/items/{id}` | 🔒 Update a menu item |
| `PATCH` | `/menu/items/{id}/availability` | 🔒 Toggle item availability |
| `DELETE` | `/menu/items/{id}` | 🔒 Delete a menu item |
| `GET` | `/menu/items/{menuItemId}/modifiers` | 🔓 List modifier groups for an item |
| `POST` | `/menu/items/{menuItemId}/modifiers` | 🔒 Create a modifier group |
| `PUT` | `/menu/items/{menuItemId}/modifiers/{groupId}` | 🔒 Update a modifier group |
| `DELETE` | `/menu/items/{menuItemId}/modifiers/{groupId}` | 🔒 Delete a modifier group |
| `POST` | `/menu/items/{menuItemId}/modifiers/{groupId}/options` | 🔒 Create a modifier option |
| `PUT` | `/menu/items/{menuItemId}/modifiers/{groupId}/options/{optionId}` | 🔒 Update a modifier option |
| `DELETE` | `/menu/items/{menuItemId}/modifiers/{groupId}/options/{optionId}` | 🔒 Delete a modifier option |

**Create item request:** `{ categoryId, name, description?, price, imageUrl?, available }`
**Availability request:** `{ available: boolean }`

---

## Tables

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/tables` | 🔒 List all tables (staff view with QR tokens) |
| `POST` | `/tables` | 🔒 Create a table |
| `PUT` | `/tables/{tableId}` | 🔒 Update a table |
| `PATCH` | `/tables/{tableId}/status` | 🔒 Update table status |
| `GET` | `/tables/{tableId}/qr` | 🔒 Get QR code data for a table |
| `POST` | `/tables/scan` | 🔓 Scan a QR token to get table info |
| `GET` | `/tables/public` | 🔓 List all tables for the public availability board |

**Create/update request:** `{ number, capacity, zone?, branchId? }`
**Status request:** `{ status: "AVAILABLE" | "OCCUPIED" | "RESERVED" | "CLOSED" }`
**Scan request:** `{ qrToken }`

---

## Orders

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/orders` | 🔒 List all orders |
| `POST` | `/orders` | 🔒 Create an order (staff) |
| `GET` | `/orders/{id}` | 🔒 Get a single order |
| `PATCH` | `/orders/{id}/status` | 🔒 Update order status |
| `DELETE` | `/orders/{id}` | 🔒 Cancel an order |
| `GET` | `/orders/pickup/{pickupCode}` | 🔒 Look up order by pickup code |
| `GET` | `/orders/dine-in/tables/{tableId}/bill` | 🔒 Get the bill for a dine-in table (staff) |
| `POST` | `/orders/dine-in/tables/{tableId}/close` | 🔒 Close a dine-in table session |
| `POST` | `/orders/dine-in/tables/{tableId}/reverse` | 🔒 Reverse a closed table session |
| `POST` | `/orders/public/dine-in` | 🔓 Place a dine-in order via QR scan |
| `GET` | `/orders/public/dine-in/tables/{tableToken}/bill` | 🔓 Get table bill (customer view, by QR token) |
| `GET` | `/orders/public/dine-in/tables/{tableToken}/tracking` | 🔓 Track orders at a table (customer view) |
| `GET` | `/tables/payment-watch?branchId` | 🔒 Admin, manager, cashier: tables that still owe money, `{tableNumber, outstanding, openOrders, allServed, lastServedAt, billRequestedAt, risk: NONE \| SERVED_UNPAID \| BILL_WAITING, minutesWaiting}`, at-risk first |
| `POST` | `/tables/{tableId}/walkout` | 🔒 Admin, manager: guests left without paying `{reason: WALKED_OUT \| REFUSED_TO_PAY \| OTHER, note?}`; writes off the unpaid orders and frees the table |
| `GET` | `/reports/walkouts?from&to&branchId&format=CSV\|PDF` | 🔒 Admin, manager: walkout report |
| `GET` | `/orders/lookup?number=` | 🔒 Admin, manager, cashier: an order by the number on the ticket (`7D63D7F5`, with or without `#`) or full id; 404 none, 409 ambiguous |
| `GET` | `/orders/public/status` | 🔓 Pickup order board: paid pickup orders from CONFIRMED to READY, each as `{orderNumber, status, updatedAt}` only (no items, table, customer or full id) |
| `POST` | `/orders/public/dine-in/tables/{tableToken}/orders/{orderId}/pay` | 🔓 Guest pays a whole (unsplit) table order by Mobile Money `{momoPhone, idempotencyKey}` |

**Create order request:** `{ type: "DINE_IN" | "PICKUP" | "DELIVERY", tableId?, deliveryAddress?, notes?, items: [{ menuItemId, quantity, modifierOptionIds? }] }`
**Public dine-in request:** `{ tableToken, notes?, guestName?, guestPhone?, items: [{ menuItemId, quantity, notes?, modifierOptionIds? }] }` (no account needed; `guestPhone` is stored on the order for staff, never on public views)
**Status update request:** `{ status }`
**Cancel request:** `{ reason?, overrideToken? }`

---

## Group Orders

| Method | Path | Description |
|--------|------|-------------|
| `POST` | `/orders/group/sessions` | 🔒 Create a group ordering session |
| `POST` | `/orders/group/sessions/{code}/join` | 🔒 Join a group session |
| `GET` | `/orders/group/sessions/{code}` | 🔒 Get group session details (participants and floor staff only) |
| `POST` | `/orders/group/sessions/{code}/items` | 🔒 Add items for a participant (with `modifierOptionIds`) |
| `PATCH` | `/orders/group/sessions/{code}/items/{itemId}` | 🔒 Change quantity/notes of your own item |
| `DELETE` | `/orders/group/sessions/{code}/items/{itemId}` | 🔒 Remove your own item (host: anyone's) |
| `POST` | `/orders/group/sessions/{code}/leave` | 🔒 Leave a session (not the host); your items are removed |
| `POST` | `/orders/group/sessions/{code}/cancel` | 🔒 Cancel a session (host, admin or manager) |
| `POST` | `/orders/group/sessions/{code}/finalize` | 🔒 Finalize a group session into an order |

**Create session request:** `{ displayName? }`
**Add items request:** `{ participantId, items: [{ menuItemId, quantity, notes?, modifierOptionIds? }] }`
**Finalize request:** `{ type, tableId?, tableToken?, deliveryAddress?, notes? }`

---

## KDS (Kitchen Display System)

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/kds/board` | 🔒 Get the KDS board (all active orders grouped by status) |

**Query params:** `branchId?`

---

## Shifts

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/shifts/active` | 🔒 List active (open) shifts |
| `POST` | `/shifts/open` | 🔒 Open a new shift |
| `POST` | `/shifts/{shiftId}/close` | 🔒 Close a shift |

**Open request:** `{ openingCash, branchId?, notes? }`
**Close request:** `{ closingCash, notes? }`

---

## Reservations

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/reservations` | 🔒 List reservations |
| `POST` | `/reservations` | 🔓 Create a reservation |
| `PATCH` | `/reservations/{id}/status` | 🔒 Update reservation status |
| `DELETE` | `/reservations/{id}` | 🔒 Cancel a reservation |

**Query params:** `date?`, `tableId?`
**Create request:** `{ tableId, customerName?, customerPhone?, partySize, reservedAt, durationMins?, notes? }`
**Status request:** `{ status: "PENDING" | "CONFIRMED" | "CANCELLED" }`

---

## Payments

| Method | Path | Description |
|--------|------|-------------|
| `POST` | `/payments/initiate` | 🔒 Initiate a payment |
| `GET` | `/payments/{paymentId}` | 🔒 Get payment details |
| `GET` | `/payments/{paymentId}/verify` | 🔒 Verify payment status with provider |
| `POST` | `/payments/{paymentId}/retry` | 🔒 Retry a failed payment |
| `GET` | `/payments/{paymentId}/receipt` | 🔒 Get receipt by payment ID |
| `GET` | `/payments/orders/{orderId}/receipt` | 🔒 Get receipt by order ID |
| `GET` | `/payments/receipts/search?q=` | 🔒 Admin, manager, cashier: receipt from the order number (`7D63D7F5`), receipt number (`RCP-…`), payment reference (`CASH-…`) or a full id |
| `POST` | `/payments/webhook` | 🔓 Payment provider webhook |

**Initiate request:** `{ orderId, method: "MOBILE_MONEY" | "CARD" | "CASH", momoPhone, idempotencyKey }`
**Retry request:** `{ momoPhone, idempotencyKey }`

---

## Financial Overrides

| Method | Path | Description |
|--------|------|-------------|
| `POST` | `/financial/discount` | 🔒 Apply a discount (requires override token) |
| `POST` | `/financial/void` | 🔒 Void a transaction (requires override token) |
| `POST` | `/financial/refund` | 🔒 Refund a transaction (requires override token) |

**Request:** `{ overrideToken }`

---

## Branches

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/branches` | 🔒 List all branches |
| `POST` | `/branches` | 🔒 Create a branch |
| `PUT` | `/branches/{id}` | 🔒 Update a branch |

**Create/update request:** `{ code, name, active }`

---

## Audit

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/audit` | 🔒 List audit events |

**Query params:** `action?`, `from?` (ISO date), `to?` (ISO date)

---

## Public Display Pages

These are Next.js pages (not API endpoints) accessible without login:

| Path | Description |
|------|-------------|
| `/tables-status` | Live table availability board — refreshes every 30s |
| `/orders-status` | Live order status board (PENDING → READY) — refreshes every 30s |
| `/menu` | Public menu browsing |
| `/order` | Customer QR-scan ordering flow |

---

## Payroll documents (HR)

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/hr/payslips/{id}/pdf` | 🔒 Payslip as PDF (payroll staff in scope; the employee once finalized). Audited `HR_PAYSLIP_DOWNLOADED` |
| `GET` / `PUT` | `/hr/employees/{id}/payout` | 🔒 An employee's payout method and bank or Mobile Money details. Edit: `hr.payroll.process` or `hr.payroll.pay`; other payroll permissions see numbers masked |
| `GET` / `PUT` | `/hr/me/payout` | 🔒 The signed-in employee's own payout details |
| `GET` | `/hr/payroll-runs/{id}/payment-files` | 🔒 `hr.payroll.pay`: people and totals per method, and who is missing payout details |
| `GET` | `/hr/payroll-runs/{id}/payment-files/{BANK\|MOBILE_MONEY}` | 🔒 `hr.payroll.pay`: bulk-payment CSV of the run's unpaid payslips for that method (finalized runs only; 409 if anyone due that way lacks details). Audited `HR_PAYMENT_FILE_EXPORTED` |

## Realtime (WebSocket)

Connect to `/ws` with `Authorization: Bearer <accessToken>` in the STOMP CONNECT frame (optional: anonymous connections
can only use public topics). Subscription rules: `documentation/WEBSOCKET_EVENTS.md`.

## Biometric attendance (gateway and admin)

Called by the local attendance gateway with its key (`X-Gateway-Key: rmgw_...` or `Authorization: Gateway rmgw_...`), not a user token:

| Method | Path | Description |
|--------|------|-------------|
| `POST` | `/attendance/gateway/events` | Batch of device events `{gatewayId, events:[{deviceSerialNumber, deviceEventId, employeeDeviceId, eventType?, authenticationMethod?, deviceTimestamp, gatewayReceivedAt?, rawEvent?}]}`; every event answered with `ACCEPTED`, `REPEAT_SCAN`, `NEEDS_REVIEW`, `UNMATCHED` or `REJECTED` (+ `duplicate`) |
| `POST` | `/attendance/gateway/heartbeat` | Health (pending, failed sends, last error, each device's status and clock offset); answers with the gateway's configuration |
| `GET` | `/attendance/gateway/config` | Gateway id and its devices (no device passwords) |
| `GET` | `/attendance/gateway/devices` | Its devices |
| `POST` | `/attendance/gateway/sync-status` | Pending / failed counts and last error |

Staff screens (`/hr/attendance-devices`): `GET /overview`, `GET|POST /gateways`, `POST /gateways/{id}/rotate-key`, `POST /gateways/{id}/revoke`, `GET|POST /devices`, `PUT /devices/{id}`, `GET|POST /device-ids`, `DELETE /device-ids/{id}`, `GET /events?filter=review|all`, `POST /events/{id}/apply|retry|dismiss`. Details and permissions: `documentation/hr/HR_TECHNICAL_DOCUMENTATION.md` (5c-bis).

---

## Store & Inventory (requisitions, waybills, returnables)

All 🔒, roles ADMIN/MANAGER/CASHIER/RIDER (the HR role has no store access). Each endpoint also checks a granular
store permission (`store.*`, see `GET /store/me/access`) and branch scope on the server. Quantities are in the item's
issue (base) unit; money is GHS. Lists return `{ items, page, size, total }` (`page` from 0, `size` ≤ 200).

| Method | Path | Permission | Description |
|--------|------|------------|-------------|
| `GET` | `/store/me/access` | any staff | Effective store permissions, branches, department, assigned stores |
| `GET` | `/store/access/permissions` | ADMIN | Permission catalogue and presets (Store Manager, Storekeeper, …) |
| `GET`/`PUT` | `/store/access/grants[/{userId}]` | ADMIN | Per-user permission grants `{ permissions: [code] }` |
| `GET`/`PUT` | `/store/settings` | read: any store role · write: `store.settings.manage` | Endorsement step, self-approval, default return days |
| `GET`/`POST`/`PUT` | `/store/units[/{id}]`, `/store/categories[/{id}]` | write: `store.settings.manage` | Units of measure, categories / subcategories |
| `GET`/`POST`/`PUT` | `/store/stores[/{id}]` | write: `store.settings.manage` | Central and departmental store locations |
| `GET` | `/store/directory/departments`, `/store/directory/staff` | store roles | Pickers (departments, recipients) |
| `GET` | `/store/items`, `/store/items/{id}` | `store.view` | Items with balances; item detail with per-store stock |
| `GET` | `/store/items/options?storeId=` | `store.view` or `store.requisition.create` | Slim item picker |
| `POST`/`PUT` | `/store/items[/{id}]` | `store.item.manage` | Create / edit an item (SKU, units + conversions, classification, levels). `ingredientId` + `ingredientFactor` (ingredient units per base unit) link a non-returnable item to a kitchen ingredient; one store item per ingredient |
| `GET` | `/store/balances` | `store.view` | Balances per store (`quarantineOnly=true` for quarantine) |
| `POST` | `/store/stock/opening` | `store.stock.opening` | `{ storeId, itemId, quantity, unitId?, unitCost?, note? }` once per store+item |
| `GET` | `/store/receipts`, `/store/receipts/{id}` | `store.view` / `store.stock.receive` / reports / audit | Goods received notes (filters `branchId, storeId, from, to, q`) |
| `POST` | `/store/receipts` | `store.stock.receive` | `{ requestKey, storeId, supplier, supplierReference?, notes?, lines: [{ itemId, unitId?, quantity, unitCost }] }`, where `unitCost` is per entered unit. Adds stock and sets the item cost to the weighted average. Same `requestKey` twice records once |
| `POST` | `/store/stock/adjustments` | `store.stock.adjust` | `{ storeId, itemId, type: STOCK_ADJUSTMENT\|WASTAGE, quantity? \| countedQuantity?, unitId?, reason }` |
| `POST` | `/store/stock/quarantine/release` | `store.quarantine.review` | `{ storeId, itemId, quantity, reason }` |
| `GET` | `/store/movements` | `store.view` / `store.audit.view` | Immutable ledger with previous/resulting balance |
| `GET` | `/store/requisitions?scope=mine\|approvals\|issue\|all` | per visibility | List requisitions |
| `GET`/`POST`/`PUT` | `/store/requisitions[/{id}]` | `store.requisition.create` | Create (optionally `submit: true`) / edit a draft |
| `POST` | `/store/requisitions/{id}/submit\|endorse\|reject\|cancel\|close-remaining` | per action | `{ comment?, version? }` (reason required for reject/cancel/close) |
| `POST` | `/store/requisitions/{id}/approve` | `store.requisition.approve` | `{ lines: [{ lineId, approvedQuantity }], comment?, version? }` |
| `POST` | `/store/requisitions/{id}/issue` | `store.issue` | `{ requestKey, recipientUserId?, lines: [{ lineId, quantity, expectedReturnDate?, cancelRest? }], shortfallReason?, notes?, version? }` → waybill. Same `requestKey` twice issues once |
| `GET` | `/store/waybills`, `/store/waybills/{id}` | per visibility | Waybill list / printable document |
| `POST` | `/store/waybills/{id}/acknowledge` | recipient, or `store.issue` + recipient PIN | `{ signature: "data:image/png;base64,…", recipientPin?, version? }` |
| `POST` | `/store/waybills/{id}/print` | viewer | Records a print (copy number, audit); no stock effect |
| `GET` | `/store/waybills/{id}/pdf` | viewer | Branded PDF (counts as a print) |
| `GET` | `/store/waybills/{id}/signature` | recipient, issuer, store operators, approvers, auditors | Signature PNG (viewing by others is audited) |
| `POST` | `/store/waybills/{id}/reverse` | `store.waybill.reverse` | `{ reason }` — only unsigned waybills |
| `GET` | `/store/obligations?state=open\|overdue\|closed\|all` | per visibility | Returnable items out, with days overdue |
| `GET`/`POST` | `/store/returns` | record: `store.return.process` | `{ requestKey, lines: [{ obligationId, quantity, condition: GOOD\|DAMAGED\|INCOMPLETE\|UNUSABLE, notes? }], returnedByUserId?, notes? }` |
| `GET`/`POST` | `/store/write-offs` | request: `store.writeoff.request` | `{ source: OBLIGATION\|QUARANTINE, obligationId? \| storeId+itemId, quantity, kind, reason, comments?, responsibleDepartmentId?, responsibleUserId? }` |
| `POST` | `/store/write-offs/{id}/approve\|reject` | `store.writeoff.approve` (not the reporter) | `{ comment?, version? }` |
| `GET` | `/store/dashboard` | `store.view` / reports / audit | Totals, alerts, overdue, recent activity; filters `branchId, storeId, departmentId, categoryId, from, to` |
| `GET` | `/store/reports`, `/store/reports/{type}` | `store.reports.view` / `store.audit.view` | Report list; JSON table preview |
| `GET` | `/store/reports/{type}/export?format=CSV\|XLSX\|PDF` | same | Download |

**Store and kitchen stock.** When a waybill is signed, each non-returnable line whose item is linked to a kitchen ingredient
is added to that branch's kitchen stock (`stock_movements` reason `FROM_STORE`, `referenceNo` = waybill number). The
quantity is converted with `ingredientFactor`, and the store's cost becomes the ingredient's cost. Food cost counts these
movements as purchases. `POST /inventory/ingredients/{id}/restock` returns 409 for a store-supplied ingredient. The signed
waybill document lists them in `kitchenSupplies`.

**Realtime.** `/topic/store.alerts` (staff with `store.view`): `{ storeItemId, sku, name, unit, available, threshold, out,
storeId, storeName, branchId, branchName }`. It is sent once, when an item's available stock in a store drops to its reorder
or minimum level, and it is re-armed once the stock is above that level again.
