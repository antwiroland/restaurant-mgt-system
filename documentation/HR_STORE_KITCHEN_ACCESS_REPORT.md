# HR, Store, Kitchen, Access Control and UI Improvements: Report

Tracks the "HR, Store, Kitchen, Access Control and UI Improvements" brief (received 2026-12-14). Each session resumes
from the first unchecked item. A box is ticked only when backend, database, frontend and tests are done and passing.

Branches: integration branch `feature/system-completion`, one `feature/sc-<name>` sub-branch per feature, merged with
`--no-ff`. Migrations continue from **V66**.

## Audit of what already exists (2026-12-14)

| # | Requirement | Found | Gap |
|---|---|---|---|
| 1 | Interview notifications | `RecruitmentService.scheduleInterview` sends one push to the interviewer only | Applicant email/SMS, HR notification, reschedule/cancel notices, reminders, no-duplicate rule, delivery status |
| 2 | `/hr/access` list | `GET /hr/access/grants` returns every staff user in one list | Server-side paging, search, status/role filters, table UI |
| 3 | `/hr/organization` departments | `GET /hr/departments` returns a full list | Paging, search, status filter, employee count, table UI |
| 4 | `/hr/employees` | Server-side paging and filters already in the API | Check the page uses them fully (total, page size, filters kept in the URL) |
| 5 | Searchable selects | None: 212 plain `<select>` elements in 78 files | A reusable searchable select (single, multi, async), then rolled out across modules |
| 6 | Out-of-stock items in requisitions | The API and form do not filter by stock | Reproduce on live data; show stock, out-of-stock badge, warnings |
| 7 | Waybills | PDF waybill, digital signature or recipient PIN acknowledgement, reversal | Upload of a physically signed copy (PDF/image), preview/download, upload history, the requested status flow |
| 8 | Store permissions | 20 granular `store.*` permissions, role defaults, per-user grants, presets (Store Manager, Storekeeper) | Map the brief's names to existing codes; separate receiving from issuing; manager-approval switch in Settings |
| 9 | Chef role | None. The kitchen display is open to ADMIN, MANAGER and CASHIER | CHEF role and `kitchen.*` permissions; kitchen receipt of supplies |
| 10 | Cashier kitchen access | Cashiers see Kitchen Display and Kitchen Stock in the sidebar, and the KDS API allows them | Remove from the cashier nav and the API, and protect the URLs |
| 11 | Least privilege | HR (`hr.*`), Store (`store.*`) and Settings (`settings.*`) grants exist; role checks elsewhere | Audit every controller; kitchen permissions; permission-change logging everywhere |
| 12 | Employees without accounts | `employees.user_id` optional and unique; create, link, unlink and create-login endpoints; leave on someone's behalf; payroll keyed on the employee; HR documents | Check every flow end to end on an account-less employee; activity and disciplinary records |
| 13 | Schedule PDF | None. A hand-written PDF writer exists (`WaybillPdfWriter`) | Schedule table PDF (day, week or month), landscape, repeated headers |
| 14 | Settings | Central Settings (V65) | Store approval switch and issuing options; interview notification options |
| 15 | Audit | Store, HR and settings audit services exist | Fill in the gaps listed in the brief |

## Plan and checklist

### A. Access boundaries (items 9, 10, 11)
- [x] CHEF role; `kitchen.*` permissions (view orders, update orders, manage display, receive items, view stock)
- [x] Cashier removed from the kitchen display and kitchen stock receiving (navigation, routes and API)
- [ ] Controller-by-controller permission audit, with permission-change logging

### B. Store (items 6, 7, 8, 14)
- [ ] Out-of-stock items selectable in requisitions, with stock shown and warnings
- [ ] Manager-approval switch in Settings, with the direct-issue flow when it is off
- [ ] Separate issuing and receiving permissions, matched to the brief's names
- [ ] Signed waybill upload (PDF/image), preview, download, history and status flow

### C. HR (items 1, 2, 3, 4, 12, 13)
- [ ] Interview notifications: applicant, interviewers and HR; reschedule/cancel; reminders; delivery status
- [ ] `/hr/access` paged table
- [ ] `/hr/organization` paged department table
- [ ] `/hr/employees` paging check
- [ ] Employees without accounts: end-to-end check, activity and disciplinary records
- [ ] Schedule PDF export

### D. Cross-cutting (items 5, 15, 16)
- [ ] Searchable select component, rolled out across the app
- [ ] Audit coverage
- [ ] Full regression run and final delivery summary

## A. Kitchen access (items 9, 10): **Done**

**Role and permissions.** There is a new `CHEF` role. `users.role` is a plain VARCHAR, so the role needs no schema
change. V66 adds `kitchen_user_permissions` for per-user grants.

| Code | Allows | Defaults |
|---|---|---|
| `kitchen.orders.view` | Opening the kitchen display and its live updates | Admin, manager, chef |
| `kitchen.orders.update` | Accepting a ticket, starting preparation, marking an order ready | Admin, manager, chef |
| `kitchen.display.manage` | Marking single items ready or not ready on the display (the order follows) | Admin, manager, chef |
| `kitchen.items.receive` | Recording kitchen deliveries (restock) and signing for store waybills of kitchen supplies | Admin, manager, chef |
| `kitchen.stock.view` | Kitchen stock, recipes, movements and kitchen receipts | Admin, manager, chef |

- Administrators can grant any of these to individual **cashiers** (Staff & Users → Kitchen access), for example
  at a branch without a chef. Riders and HR officers cannot be granted them. Every change is audited
  (`KITCHEN_PERMISSIONS_CHANGED`, with the codes added and removed).
- Chefs hold no admin, HR, cashier, payment, menu or store-management access. As staff they keep self-service: their
  own schedule, leave and payslips if linked to an employee, and store requisitions. Chefs are tied to their branch
  like managers and cashiers.

**Cashier restrictions (enforced by the API, not only the menu).**
- Cashiers can no longer:
  - open `GET /kds/board`
  - move an order to PREPARING or READY
  - mark items ready
  - see kitchen stock, recipes or receipts
  - record kitchen restocks
  - subscribe to the kitchen low-stock topic
- Cashiers keep accepting orders, payments, billing, receipts, pickup hand-over and serving (COMPLETED).
- Chefs, and anyone else outside the front of house, may only accept, start and ready orders. Serving and hand-over
  answer 403.
- Web:
  - The Kitchen Display and Kitchen Stock menu items need the permission.
  - `/kds` and `/inventory` are wrapped in a guard, so typing the address shows "Kitchen staff only".
  - The orders page shows "With the kitchen" instead of "Start prep" and "Mark ready".
  - The cashier phone bar no longer has the kitchen display.

**Kitchen receiving.**
- Store waybills that put stock into the kitchen (a consumable store item linked to a kitchen ingredient) must be
  received by kitchen staff (`kitchen.items.receive`).
- This is checked twice: when the storekeeper names the recipient (403, so nothing is issued) and again when the
  recipient signs.
- A new endpoint, `GET /inventory/receipts`, lists restocks and waybill supplies, and the Kitchen Stock page shows
  them.

**Audit.**
- `KITCHEN_ORDER_UPDATED`: each kitchen status step and item tick, with before and after values and the role.
- `KITCHEN_STOCK_RECEIVED`: restocks.
- `STORE_KITCHEN_SUPPLIED`: waybill supplies (already existed).

**Endpoints.**
- New:
  - `GET /kitchen/me/access`
  - `GET /kitchen/access/permissions`
  - `GET /kitchen/access/grants`
  - `PUT /kitchen/access/grants/{userId}`
  - `GET /inventory/receipts`
- Changed:
  - `GET /kds/board`
  - `PATCH /orders/{id}/status`
  - `PATCH /orders/{id}/items/{itemId}/ready`
  - `/inventory/ingredients` (GET, restock, movements) and the `/inventory` recipe GETs
  - `POST /orders/{id}/print/kitchen` (chefs may reprint)
- All staff self-service, HR and store endpoints now include CHEF in their staff role lists.

**Tests.**
- New backend `KitchenAccessIntegrationTest` (4 tests):
  - a chef runs the kitchen but is refused the till, users, HR, store and settings
  - a cashier is refused every kitchen operation but keeps the till and hand-over
  - an admin grants and revokes kitchen work for one cashier, with audit
  - customers and HR officers are refused
- `StoreKitchenIntegrationTest` now checks that a cashier cannot be named to receive kitchen supplies.
- Twelve existing test classes now use a chef for kitchen steps.
- New web `features/kitchen/kitchen.test.tsx` (8 tests): navigation per role, the page guard, the grants panel and
  receipts.

**Also fixed (found while testing).**
- The Settings menu item from the previous change appeared for riders and cashiers, who have no settings sections.
  It is now for admins, managers and HR officers.
- HR officers could not open `/settings` at all, although HR rules now live there.

## Session log

- 2026-12-14: brief received; audit above.
- 2026-12-14: section A (Chef role, kitchen permissions, cashier restrictions, kitchen receiving) implemented and tested.

---

# Store management and stock control (second brief, 2026-12-15)

Branch `feature/sc-store-complete`. This brief takes over section B of the plan above (out-of-stock requests, waybill
uploads, store permissions and the approval setting).

## What already existed

| Area | State before this work |
|---|---|
| Permissions | 20 `store.*` permissions, role defaults, per-user grants, presets; no Store role |
| Ledger | Every movement posted through `StockLedgerService` (`store_stock_movements`) with type, quantity, store, reference, user and time; balances per state (available, quarantine, on loan) |
| Receiving | One-step goods received note: supplier as free text, one reference, quantity and cost per line; posts to stock at once |
| Requisitions | Draft → (optional department endorsement) → pending approval → approved → issued, by anyone with `store.requisition.approve` |
| Waybills | PDF, recipient digital signature or PIN, reversal; no upload of a signed paper copy, no completion step |
| Returns | Return against the issue (obligations), conditions GOOD / DAMAGED / INCOMPLETE / UNUSABLE; only GOOD goes back to available |
| Write-offs | Missing, lost, damaged, unusable and expired, with approval |
| Reports | Dashboard and 10+ reports with XLSX export |

## Plan

| Brief item | Work |
|---|---|
| 1 Store account and permissions | New `STORE` role holding only `store.view` by default; new permissions for suppliers, recording (draft) receipts, viewing waybills and uploading signed waybills; mapping table for the suggested permission names |
| 2 Supplier receiving | Draft → confirm; invoice and delivery note numbers, date received, received by, confirmed by; per line ordered / received / damaged / rejected quantities, batch, expiry, remarks; only accepted quantity enters stock; duplicate invoice check; attachments; receipt PDF |
| 3 Suppliers | `store_suppliers` with contact, tax ID, status, notes; existing receipt suppliers imported; history, items supplied, deliveries, documents |
| 4 Approval modes | Setting with three modes (manager/admin, store review, none), editable by admins and managers in Settings; stored on each requisition at submission so later changes do not move requisitions already in progress |
| 5 Issuing and signed waybill | Signed copy upload (PDF or image, checked by content, private storage, history kept, no silent replacement); store officer accepts it, which completes the waybill; documented exception; requisition COMPLETED only when every waybill is complete; PDF shows requested, approved and issued quantities and both signature lines |
| 6–7 Ledger and returns | Already in place; checked against the brief |
| 8 Dashboard and reports | Add supplier, receiving discrepancy and outstanding waybill reports, plus pending-approval and awaiting-issue counts |
| 9 Separation of duties | Enforced in the services (see the approval modes) |
| 10 Tests | Integration tests for each acceptance item |

## Done (2026-12-15)

Migration `V67__store_management.sql` adds suppliers, receipt confirmation fields and per-line discrepancies, store documents,
the approval mode and signed-waybill settings, the approval mode recorded on each requisition, waybill paperwork status, and
consumable returns. It does not change any applied migration. Existing rows are backfilled as follows:

- Receipts are marked confirmed, with suppliers imported from their text.
- Requisitions get no mode (they keep the old rule).
- Waybills are marked as not needing a signed copy.

### Permission names in the brief and the codes used

| Brief | Code |
|---|---|
| STORE_VIEW_INVENTORY | `store.view` |
| STORE_MANAGE_ITEMS | `store.item.manage` |
| STORE_RECEIVE_SUPPLIER_STOCK | `store.stock.receive` (record and confirm) |
| STORE_CREATE_PURCHASE_RECEIPTS | `store.receipt.create` (record for confirmation) |
| STORE_VIEW_SUPPLIERS / STORE_MANAGE_SUPPLIERS | `store.supplier.view` / `store.supplier.manage` |
| STORE_VIEW_REQUISITIONS | `store.requisition.view_all` |
| STORE_APPROVE_REQUISITIONS | `store.requisition.approve` (only in Store approval mode; Manager mode needs an admin or manager) |
| STORE_ISSUE_ITEMS, STORE_GENERATE_WAYBILLS | `store.issue` (issuing generates the waybill) |
| STORE_RECEIVE_RETURNED_ITEMS | `store.return.process` |
| STORE_VIEW_WAYBILLS | `store.waybill.view` |
| STORE_UPLOAD_SIGNED_WAYBILLS | `store.waybill.upload_signed` |
| STORE_MANAGE_STOCK_ADJUSTMENTS | `store.stock.adjust` |
| STORE_VIEW_STOCK_REPORTS | `store.reports.view` |
| (completion exception) | `store.waybill.exception` |

A `STORE` account gets only `store.view` from its role. An admin grants the rest per person in Store Setup › Access. The
presets are Receiving Officer, Issuing Officer, Store Reviewer, Storekeeper, Store Manager, Purchasing Officer and Auditor.
They are starting points and do not grant anything automatically.

### What each item does now

**1. Store accounts.** The `STORE` role can be chosen in Staff & Users and in HR (employee login). It signs in to `/store`. It
sees the store menu only as far as its grants allow, plus its own schedule and HR self-service.

**2. Receiving.** A delivery is recorded with:

- Supplier, invoice number, delivery note number and date received.
- Per line: ordered, received, damaged and rejected quantities, unit cost, batch, expiry and remarks.

It can be saved for confirmation (draft) or confirmed at once. Only confirmation adds stock, and only the accepted quantity
(received − damaged − rejected). Confirming twice is refused, so stock is never added twice.

- The same supplier invoice cannot be processed twice.
- Batch and expiry are required for items that track them, and expired goods are refused.
- Invoices and delivery notes can be attached (PDF, PNG or JPEG, checked by content, 5 MB).
- A receipt PDF can be downloaded.
- Who recorded and who confirmed are both kept. Cancelling a draft needs a reason.

**3. Suppliers.** A new Store › Suppliers page lets you register, edit, activate and deactivate suppliers. Each supplier's
page shows its deliveries with invoices and documents, and the items it has supplied, with quantities, value and last price.

**4. Approval mode.** Settings › Store sets the mode: Manager/Admin approval, Store approval, or No additional approval.

- Only admins and managers can change it, and each change is logged with before and after values.
- Each requisition keeps the mode it was submitted under, so a change never moves one already in progress.
- In Manager mode, store accounts cannot approve, even with the permission.
- In Store mode, the store can approve, reject or partly approve, but never more than it holds.
- In No-approval mode, requisitions go straight to issue, and the store still controls issuing.

**5. Signed waybill.** When the setting is on (the default), an issued waybill waits for the copy signed by both parties.

- The issuer, the recipient, or anyone with `store.waybill.upload_signed` uploads it.
- Another store officer checks it and accepts or rejects it. Rejecting needs a reason, and the rejected copy is kept.
- The requisition becomes COMPLETED only when every waybill is complete. The alternative is an exception completion by
  someone with `store.waybill.exception`, with the reason recorded.
- The PDF and the printed page carry signature and date lines for both parties.
- A waybill cannot be reversed once a signed copy is uploaded.

**6. Ledger.** No change was needed. Every movement records item, type, quantity, before and after balances, store,
department, reference, user and time.

**7. Returns.** Returnable items come back against their loan, as before. Consumables can now come back too, against the
waybill line they were issued on, never more than was issued. GOOD items return to available stock; anything else goes to
quarantine. Returns are allowed once the waybill is signed digitally or its signed paper copy is accepted.

**8. Dashboard and reports.**

- New dashboard counts:
  - Awaiting approval, split between managers, store and departments.
  - Ready to issue.
  - Signed waybills not uploaded or waiting to be checked.
  - Deliveries to confirm.
- The dashboard also shows recent deliveries.
- New reports:
  - Out of stock.
  - Stock received by supplier (with discrepancies, batch and expiry).
  - Supplier transaction history.
  - Stock issued by department.
  - Stock adjustments.
  - Damaged and expired.
  - Outstanding signed waybills.
- Filters are store, department, supplier, item, movement type and dates. Exports are CSV, Excel and PDF.

**9. Separation of duties.**

- In Manager or Store mode, the person who raised a requisition cannot issue it.
- The uploader of a signed copy cannot accept it (admins excepted).
- Every step is in the approval history and the audit log.

### Tests

- Backend: `StoreManagementIntegrationTest` covers acceptance items 1–13:
  - Receiving-only and issuing-only accounts.
  - Draft and confirm.
  - Duplicate invoice.
  - The three approval modes, including a requisition already in progress when the mode changes.
  - The store unable to bypass manager approval.
  - Issue, PDF, signed-copy upload and review.
  - Stock up and down.
  - Consumable returns.
  - Movement history and audit.
  - Refused requests.
- Backend: `StoreKitchenIntegrationTest` now registers suppliers before receiving, and checks that a storekeeper cannot
  register one while receiving.
- Full backend suite: 717 tests, 0 failures.
- Web: `storeManagement.test.tsx` covers:
  - The STORE role's landing page and menu for receiving-only and issuing-only accounts.
  - The Settings › Store confirmation and versioned save.
  - The view-only state.
  - Signed-copy upload and review.
- Full web suite: 214 tests pass. `tsc`, `eslint` (changed files) and `next build` are clean.
