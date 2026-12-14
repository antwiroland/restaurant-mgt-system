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
