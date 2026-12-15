import type { IconName } from "@/components/Icon";
import type { StaffRole } from "@/lib/apiClient";

/**
 * Single source of truth for staff navigation.
 *
 * `roles` mirrors the backend @PreAuthorize guards for the endpoints each page
 * depends on. Hiding a link is a usability measure only — the API still
 * enforces authorization on every request.
 */
export type NavItem = {
  label: string;
  href: string;
  icon: IconName;
  roles: StaffRole[];
  description?: string;
  /**
   * HR items: shown only when the user holds at least one of these HR permission codes
   * ("self" = the account is linked to an employee record). Checked against /hr/me/access.
   */
  hr?: string[];
  /** Store items: shown only when the user holds one of these store permission codes (from /store/me/access). */
  store?: string[];
  /** Kitchen items: shown only when the user holds one of these kitchen permission codes (from /kitchen/me/access). */
  kitchen?: string[];
};

export type NavGroup = { title: string; items: NavItem[] };

const OPS: StaffRole[] = ["ADMIN", "MANAGER", "CASHIER"];
const MGMT: StaffRole[] = ["ADMIN", "MANAGER"];
/** Kitchen screens: chefs and managers by role; a cashier only when an admin has granted the kitchen permission. */
const KITCHEN_ROLES: StaffRole[] = ["ADMIN", "MANAGER", "CASHIER", "CHEF"];
const STAFF: StaffRole[] = ["ADMIN", "MANAGER", "CASHIER", "RIDER", "CHEF", "STORE"];
/** HR screens: every staff role (filtered further by HR permission) plus the HR role, which sees nothing else. */
const HR_STAFF: StaffRole[] = [...STAFF, "HR"];

export const navGroups: NavGroup[] = [
  {
    title: "Service",
    items: [
      { label: "Dashboard", href: "/dashboard", icon: "dashboard", roles: MGMT, description: "Today's performance" },
      { label: "Point of Sale", href: "/pos", icon: "register", roles: OPS, description: "Take orders and payments" },
      { label: "Orders", href: "/orders", icon: "receipt", roles: OPS, description: "Track every order" },
      { label: "Courses", href: "/dining", icon: "flame", roles: OPS, description: "Release courses to the kitchen" },
      { label: "Kitchen Display", href: "/kds", icon: "chef", roles: KITCHEN_ROLES, kitchen: ["kitchen.orders.view"], description: "Live kitchen tickets" },
      { label: "Floor & Tables", href: "/tables", icon: "table", roles: OPS, description: "Seating and bills" },
      { label: "Reservations", href: "/reservations", icon: "calendar", roles: OPS, description: "Bookings" },
      { label: "Pickup", href: "/orders/pickup", icon: "bag", roles: OPS, description: "Hand over by code" },
      { label: "Group Orders", href: "/group-ordering", icon: "group", roles: OPS, description: "Shared carts" },
      { label: "Delivery", href: "/delivery", icon: "scooter", roles: OPS, description: "Dispatch and zones" },
      { label: "My Deliveries", href: "/rider", icon: "route", roles: ["RIDER"], description: "Your assigned drops" },
      { label: "Schedule", href: "/schedule", icon: "timer", roles: STAFF, description: "Rota and time clock" },
    ],
  },
  {
    title: "Money",
    items: [
      { label: "Payments", href: "/payments", icon: "card", roles: OPS },
      { label: "Receipts", href: "/receipts", icon: "note", roles: OPS },
      { label: "Financial", href: "/financial", icon: "chart", roles: OPS },
      { label: "Cash Shifts", href: "/shifts", icon: "clock", roles: OPS },
      { label: "Reports", href: "/reports", icon: "trend", roles: MGMT },
    ],
  },
  {
    title: "Menu",
    items: [
      { label: "Menu Builder", href: "/menu", icon: "book", roles: MGMT },
      { label: "Offers", href: "/offers", icon: "tag", roles: MGMT },
      { label: "Kitchen Stock & Recipes", href: "/inventory", icon: "box", roles: KITCHEN_ROLES, kitchen: ["kitchen.stock.view", "kitchen.items.receive"], description: "What the kitchen holds, uses and receives" },
      { label: "Guest Feedback", href: "/feedback", icon: "star", roles: MGMT },
    ],
  },
  {
    title: "Store",
    items: [
      { label: "Store Dashboard", href: "/store", icon: "chart", roles: STAFF, store: ["store.view", "store.reports.view", "store.audit.view"], description: "Stock, requests and returnables" },
      { label: "Items & Stock", href: "/store/items", icon: "box", roles: STAFF, store: ["store.view"], description: "Catalogue, balances, opening stock" },
      { label: "Goods Received", href: "/store/receiving", icon: "download", roles: STAFF, store: ["store.stock.receive", "store.receipt.create", "store.audit.view"], description: "Deliveries from suppliers" },
      { label: "Suppliers", href: "/store/suppliers", icon: "scooter", roles: STAFF, store: ["store.supplier.view", "store.supplier.manage", "store.stock.receive", "store.receipt.create", "store.reports.view"], description: "Who delivers, what and when" },
      { label: "Requisitions", href: "/store/requisitions", icon: "clipboard", roles: STAFF, store: ["store.requisition.create", "store.requisition.approve", "store.requisition.endorse", "store.issue", "store.requisition.view_all"], description: "Request, approve and issue" },
      { label: "Waybills", href: "/store/waybills", icon: "note", roles: STAFF, store: ["store.requisition.create", "store.issue", "store.waybill.view", "store.waybill.upload_signed", "store.audit.view", "store.requisition.view_all"], description: "Issue documents and signed copies" },
      { label: "Returns & Write-offs", href: "/store/returns", icon: "refresh", roles: STAFF, store: ["store.requisition.create", "store.return.process", "store.writeoff.request", "store.writeoff.approve", "store.view"], description: "Outstanding returnables, overdue, quarantine" },
      { label: "Stock Ledger", href: "/store/movements", icon: "book", roles: STAFF, store: ["store.view", "store.audit.view"], description: "Every stock movement" },
      { label: "Store Reports", href: "/store/reports", icon: "download", roles: STAFF, store: ["store.reports.view", "store.audit.view"], description: "CSV, Excel and PDF exports" },
      { label: "Store Setup", href: "/store/setup", icon: "settings", roles: STAFF, store: ["store.settings.manage"], description: "Stores, units, categories, access" },
    ],
  },
  {
    title: "Human Resources",
    items: [
      { label: "HR Dashboard", href: "/hr", icon: "chart", roles: HR_STAFF, hr: ["hr.reports.view"], description: "Workforce at a glance" },
      { label: "HR Reports", href: "/hr/reports", icon: "download", roles: HR_STAFF, hr: ["hr.reports.view"], description: "Registers and exports (CSV)" },
      { label: "Employees", href: "/hr/employees", icon: "users", roles: HR_STAFF, hr: ["hr.employee.view"], description: "Employee directory" },
      { label: "Shift Schedule", href: "/hr/schedule", icon: "calendar", roles: HR_STAFF, hr: ["hr.schedule.view"], description: "Build and publish rotas" },
      { label: "Attendance", href: "/hr/attendance", icon: "clock", roles: HR_STAFF, hr: ["hr.attendance.view"], description: "Clock-ins, lateness, corrections" },
      { label: "Attendance Devices", href: "/hr/attendance/devices", icon: "shield", roles: HR_STAFF, hr: ["hr.attendance.view", "hr.settings.manage"], description: "Biometric terminals, gateways, scan review" },
      { label: "Leave", href: "/hr/leave", icon: "calendar", roles: HR_STAFF, hr: ["hr.leave.approve", "hr.leave.manage"], description: "Requests, balances, entitlements" },
      { label: "Timesheets", href: "/hr/timesheets", icon: "note", roles: HR_STAFF, hr: ["hr.timesheet.review", "hr.payroll.view", "hr.payroll.process"], description: "Review, approve, lock" },
      { label: "Payroll", href: "/hr/payroll", icon: "cash", roles: HR_STAFF, hr: ["hr.payroll.view", "hr.payroll.process", "hr.payroll.approve", "hr.payroll.finalize", "hr.payroll.pay"], description: "Runs, payslips, deductions" },
      { label: "Tips & Service Charge", href: "/hr/tips", icon: "star", roles: HR_STAFF, hr: ["hr.tips.manage", "hr.service_charge.manage", "hr.payroll.view", "hr.payroll.process"], description: "Share tips and service charge" },
      { label: "Recruitment", href: "/hr/recruitment", icon: "user", roles: HR_STAFF, hr: ["hr.recruitment.manage"], description: "Vacancies and candidates" },
      { label: "Performance", href: "/hr/performance", icon: "star", roles: HR_STAFF, hr: ["hr.performance.manage"], description: "Review cycles and scores" },
      { label: "Training", href: "/hr/training", icon: "book", roles: HR_STAFF, hr: ["hr.training.manage"], description: "Courses, results, certificates" },
      { label: "Branch Workforce", href: "/hr/branches", icon: "store", roles: HR_STAFF, hr: ["hr.branch.view", "hr.employee.view"], description: "Headcount by branch" },
      { label: "Departments & Positions", href: "/hr/organisation", icon: "clipboard", roles: HR_STAFF, hr: ["hr.employee.view", "hr.department.manage", "hr.position.manage"] },
      { label: "HR Access", href: "/hr/access", icon: "shield", roles: ["ADMIN"], description: "Grant HR permissions" },
      { label: "My Schedule", href: "/hr/my-schedule", icon: "timer", roles: HR_STAFF, hr: ["self"], description: "Shifts, swaps, availability" },
      { label: "My Leave", href: "/hr/my-leave", icon: "calendar", roles: HR_STAFF, hr: ["self"], description: "Balances and leave requests" },
      { label: "My Payslips", href: "/hr/my-payslips", icon: "receipt", roles: HR_STAFF, hr: ["self"], description: "Your pay" },
      { label: "My Reviews", href: "/hr/my-reviews", icon: "star", roles: HR_STAFF, hr: ["self"], description: "Evaluations to complete and your reviews" },
      { label: "My Training", href: "/hr/my-training", icon: "book", roles: HR_STAFF, hr: ["self"], description: "Your courses and certificates" },
      { label: "My HR Profile", href: "/hr/me", icon: "user", roles: HR_STAFF, hr: ["self"], description: "Your employment record" },
    ],
  },
  {
    title: "Admin",
    items: [
      { label: "Staff & Users", href: "/users", icon: "users", roles: ["ADMIN"] },
      { label: "Branches", href: "/branches", icon: "store", roles: MGMT },
      { label: "Billing & Tax", href: "/billing", icon: "cash", roles: MGMT },
      { label: "Printers", href: "/printers", icon: "print", roles: MGMT },
      { label: "Audit Log", href: "/audit", icon: "shield", roles: MGMT },
      { label: "Admin Panel", href: "/admin", icon: "settings", roles: MGMT },
      { label: "Settings", href: "/settings", icon: "settings", roles: ["ADMIN", "MANAGER", "HR"], description: "Restaurant, payments, orders, messages, HR and payroll settings" },
    ],
  },
  {
    title: "You",
    items: [{ label: "My Account", href: "/account", icon: "user", roles: HR_STAFF, description: "Password and profile" }],
  },
];

const allItems = navGroups.flatMap((group) => group.items);

/**
 * Navigation for a role. HR, store and kitchen items additionally require a matching permission; pass the checkers
 * from useHrAccess(), useStoreAccess() and useKitchenAccess(). Without a checker (access not loaded yet) they stay hidden.
 */
export function navForRole(
  role: StaffRole | undefined,
  canHr?: (...anyOf: string[]) => boolean,
  canStore?: (...anyOf: string[]) => boolean,
  canKitchen?: (...anyOf: string[]) => boolean,
): NavGroup[] {
  if (!role) return [];
  return navGroups
    .map((group) => ({
      ...group,
      items: group.items.filter((item) => item.roles.includes(role)
        && (!item.hr || (canHr ? canHr(...item.hr) : false))
        && (!item.store || (canStore ? canStore(...item.store) : false))
        && (!item.kitchen || (canKitchen ? canKitchen(...item.kitchen) : false))),
    }))
    .filter((group) => group.items.length > 0);
}

export function isActivePath(pathname: string, href: string): boolean {
  return pathname === href || pathname.startsWith(`${href}/`);
}

/** Most specific nav item matching the path (so /orders/pickup beats /orders). */
export function navItemForPath(pathname: string): NavItem | undefined {
  return allItems
    .filter((item) => isActivePath(pathname, item.href))
    .sort((a, b) => b.href.length - a.href.length)[0];
}

/** Whether a role may open a staff route. Unknown routes are allowed. */
export function canAccessPath(role: StaffRole | undefined, pathname: string): boolean {
  if (!role) return false;
  // everyone signed in to the staff app has their own notifications
  if (isActivePath(pathname, "/notifications")) return role !== "CUSTOMER";
  const item = navItemForPath(pathname);
  // the HR role works only in HR (and its own account), even on pages that are not in the menu
  if (role === "HR" && !isActivePath(pathname, "/hr") && !isActivePath(pathname, "/account") && !isActivePath(pathname, "/settings")) return false;
  if (!item) return role !== "RIDER" && role !== "CUSTOMER";
  return item.roles.includes(role);
}

/** Thumb-reach bar on phones: the five most-used destinations per role. */
const bottomByRole: Partial<Record<StaffRole, string[]>> = {
  ADMIN: ["/dashboard", "/pos", "/orders", "/kds", "/tables"],
  MANAGER: ["/dashboard", "/pos", "/orders", "/kds", "/tables"],
  CASHIER: ["/pos", "/orders", "/tables", "/orders/pickup", "/payments"],
  CHEF: ["/kds", "/inventory", "/schedule", "/account"],
  STORE: ["/store", "/store/requisitions", "/store/receiving", "/store/waybills", "/account"],
  RIDER: ["/rider", "/schedule", "/account"],
  HR: ["/hr", "/hr/employees", "/hr/leave", "/hr/attendance", "/hr/payroll"],
};

export function bottomNavForRole(role: StaffRole | undefined): NavItem[] {
  if (!role) return [];
  return (bottomByRole[role] ?? [])
    .map((href) => allItems.find((item) => item.href === href))
    .filter((item): item is NavItem => !!item);
}

export const roleLabel: Record<StaffRole, string> = {
  ADMIN: "Owner / Admin",
  MANAGER: "Manager",
  CASHIER: "Cashier",
  RIDER: "Rider",
  CUSTOMER: "Customer",
  HR: "HR Officer",
  CHEF: "Chef",
  STORE: "Store officer",
};
