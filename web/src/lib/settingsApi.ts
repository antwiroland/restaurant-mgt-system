import { apiRequest, type StaffSession } from "@/lib/apiClient";

/**
 * Admin Settings (backend /settings). Secret values are write-only: views carry `...Set` flags, never the value.
 * Send a secret only to replace it; leave it out (or blank) to keep the saved one; send the matching `clear...`
 * flag to remove it.
 */

export type SectionKey =
  | "general" | "mail" | "payments" | "orders" | "tables" | "loyalty" | "hr" | "inventory" | "store" | "email" | "notifications" | "payroll";

export type SectionAccess = { key: SectionKey; label: string; sensitive: boolean; canView: boolean; canManage: boolean; branchOverrides: boolean };
export type SettingsOverview = { sections: SectionAccess[]; canManageAccess: boolean };
export type Meta = { version: number; updatedAt?: string | null; updatedBy?: string | null };
export type Outcome = { ok: boolean; message: string };

export type MailView = {
  enabled: boolean; host?: string | null; port: number; username?: string | null; passwordSet: boolean; auth: boolean;
  security: "NONE" | "STARTTLS" | "SSL"; fromAddress?: string | null; fromName?: string | null; replyTo?: string | null; meta: Meta;
};
export type MailRequest = {
  enabled: boolean; host?: string | null; port: number; username?: string | null; password?: string | null; clearPassword?: boolean;
  auth: boolean; security: MailView["security"]; fromAddress: string; fromName?: string | null; replyTo?: string | null; version?: number;
};

export type PaymentsView = {
  gateway: "SIMULATED" | "PAYSTACK"; paystackEnvironment: "TEST" | "LIVE"; paystackPublicKey?: string | null; paystackSecretKeySet: boolean;
  callbackUrl?: string | null; cashEnabled: boolean; mobileMoneyEnabled: boolean; cardEnabled: boolean; onlineChannels: string[];
  requireOpenShiftForCash: boolean; pendingCheckAfterMinutes: number; currency: string; webhookUrl: string; meta: Meta;
};
export type PaymentsRequest = Omit<PaymentsView, "paystackSecretKeySet" | "currency" | "webhookUrl" | "meta"> & {
  paystackSecretKey?: string | null; clearPaystackSecretKey?: boolean; version?: number;
};
export const PAYSTACK_CHANNELS = ["mobile_money", "card", "bank", "ussd", "bank_transfer", "qr"] as const;

export type BranchOverride = { branchId: string; branchName: string };

export type OrdersValues = {
  acceptingOnlineOrders: boolean | null; pausedMessage: string | null; pickupEnabled: boolean | null; deliveryEnabled: boolean | null;
  minimumOrderAmount: number | null; customerCanCancelPending: boolean | null; unpaidPickupExpiryMinutes: number | null;
  groupOrderIdleExpiryHours: number | null; feedbackWindowDays: number | null; defaultBranchId: string | null;
};
export type OrdersEffective = { [K in keyof OrdersValues]: NonNullable<OrdersValues[K]> | null };
export type OrdersView = {
  branchId?: string | null; branchName?: string | null; values: OrdersValues; effective: OrdersEffective; overrides: BranchOverride[]; meta: Meta;
};
export type OrdersRequest = Partial<OrdersValues> & { branchId?: string | null; version?: number };

export type TablesValues = {
  qrOrderingEnabled: boolean | null; onlineReservationsEnabled: boolean | null; reservationHoldBeforeMinutes: number | null;
  reservationNoShowAfterMinutes: number | null; servedUnpaidAlertMinutes: number | null; billWaitingAlertMinutes: number | null;
};
export type TablesView = {
  branchId?: string | null; branchName?: string | null; values: TablesValues; effective: { [K in keyof TablesValues]: NonNullable<TablesValues[K]> };
  overrides: BranchOverride[]; meta: Meta;
};
export type TablesRequest = Partial<TablesValues> & { branchId?: string | null; version?: number };

export type LoyaltyView = {
  enabled: boolean; pointsPerUnit: number; pointValue: number; minRedeemPoints: number; maxRedeemPercent: number;
  eligibleOrderTypes: string[]; notifyOnEarn: boolean; currency: string; meta: Meta;
};
export type LoyaltyRequest = Omit<LoyaltyView, "currency" | "meta"> & { version?: number };

export type HrView = { clockPinMaxAttempts: number; clockPinLockoutMinutes: number; leaveNonWorkingDays: string[]; meta: Meta };
export type HrRequest = Omit<HrView, "meta"> & { version?: number };

export type InventoryView = { blockWhenInsufficient: boolean; meta: Meta };

export type TemplateView = {
  type: string; label: string; audience: string; placeholders: string[]; enabled: boolean; subject: string; body: string; customised: boolean;
};
export type EmailView = { enabled: boolean; staffCopyAddress?: string | null; mailDelivering: boolean; templates: TemplateView[]; meta: Meta };
export type TemplateRequest = { enabled: boolean; subject: string; body: string };

export type NotificationsView = {
  pushProvider: "LOG" | "EXPO"; expoAccessTokenSet: boolean; smsProvider: "LOG" | "HUBTEL" | "ARKESEL"; smsSenderId: string;
  hubtelClientId?: string | null; hubtelClientSecretSet: boolean; arkeselApiKeySet: boolean; whatsappProvider: "LOG" | "META";
  whatsappAccessTokenSet: boolean; whatsappPhoneNumberId?: string | null; whatsappTemplateName?: string | null;
  whatsappTemplateLanguage?: string | null; defaultCountryCode: string; ordersPush: boolean; reservationsPush: boolean;
  reservationMessages: boolean; paymentsPush: boolean; inventoryAlerts: boolean; hrPush: boolean; payrollPush: boolean; meta: Meta;
};
export type NotificationsRequest = Omit<NotificationsView,
  "expoAccessTokenSet" | "hubtelClientSecretSet" | "arkeselApiKeySet" | "whatsappAccessTokenSet" | "meta"> & {
  expoAccessToken?: string | null; clearExpoAccessToken?: boolean; hubtelClientSecret?: string | null; clearHubtelClientSecret?: boolean;
  arkeselApiKey?: string | null; clearArkeselApiKey?: boolean; whatsappAccessToken?: string | null; clearWhatsappAccessToken?: boolean;
  version?: number;
};

export type PayrollView = { disbursementProvider: "NONE" | "PAYSTACK"; payoutCheckAfterMinutes: number; notifyPayslips: boolean; paystackReady: boolean; meta: Meta };
export type PayrollRequest = Omit<PayrollView, "paystackReady" | "meta"> & { version?: number };

export type UserGrants = { userId: string; name: string; role: string; permissions: string[] };
export type GrantsView = { grantable: string[]; users: UserGrants[] };

const auth = (s: StaffSession) => ({ token: s.accessToken });
const put = <T>(s: StaffSession, path: string, body: unknown) => apiRequest<T>(path, { ...auth(s), method: "PUT", body });
const post = <T>(s: StaffSession, path: string, body?: unknown) => apiRequest<T>(path, { ...auth(s), method: "POST", body });
const branchQuery = (branchId?: string | null) => (branchId ? `?branchId=${encodeURIComponent(branchId)}` : "");

export const getSettingsOverview = (s: StaffSession) => apiRequest<SettingsOverview>("/settings", auth(s));

export const getMailSettings = (s: StaffSession) => apiRequest<MailView>("/settings/mail", auth(s));
export const saveMailSettings = (s: StaffSession, r: MailRequest) => put<MailView>(s, "/settings/mail", r);
export const testMailConnection = (s: StaffSession, r: MailRequest) => post<Outcome>(s, "/settings/mail/test-connection", r);
export const sendTestEmail = (s: StaffSession, to: string, settings: MailRequest) => post<Outcome>(s, "/settings/mail/test-email", { to, settings });

export const getPaymentSettings = (s: StaffSession) => apiRequest<PaymentsView>("/settings/payments", auth(s));
export const savePaymentSettings = (s: StaffSession, r: PaymentsRequest) => put<PaymentsView>(s, "/settings/payments", r);

export const getOrderSettings = (s: StaffSession, branchId?: string | null) => apiRequest<OrdersView>(`/settings/orders${branchQuery(branchId)}`, auth(s));
export const saveOrderSettings = (s: StaffSession, r: OrdersRequest) => put<OrdersView>(s, "/settings/orders", r);
export const removeOrderOverride = (s: StaffSession, branchId: string) =>
  apiRequest<OrdersView>(`/settings/orders/branches/${branchId}`, { ...auth(s), method: "DELETE" });

export const getTableSettings = (s: StaffSession, branchId?: string | null) => apiRequest<TablesView>(`/settings/tables${branchQuery(branchId)}`, auth(s));
export const saveTableSettings = (s: StaffSession, r: TablesRequest) => put<TablesView>(s, "/settings/tables", r);
export const removeTableOverride = (s: StaffSession, branchId: string) =>
  apiRequest<TablesView>(`/settings/tables/branches/${branchId}`, { ...auth(s), method: "DELETE" });

export const getLoyaltySettings = (s: StaffSession) => apiRequest<LoyaltyView>("/settings/loyalty", auth(s));
export const saveLoyaltySettings = (s: StaffSession, r: LoyaltyRequest) => put<LoyaltyView>(s, "/settings/loyalty", r);

export const getHrSettings = (s: StaffSession) => apiRequest<HrView>("/settings/hr", auth(s));
export const saveHrSettings = (s: StaffSession, r: HrRequest) => put<HrView>(s, "/settings/hr", r);

export type ApprovalModeKey = "MANAGER" | "STORE" | "NONE";
export type StoreSettingsView = {
  requisitionApprovalMode: ApprovalModeKey; requireDepartmentEndorsement: boolean; allowSelfApproval: boolean; requireSignedWaybill: boolean;
  defaultReturnDays: number; expiryWarningDays: number; meta: Meta;
};
export type StoreSettingsRequest = Omit<StoreSettingsView, "meta"> & { version?: number };
export const getStoreSettings = (s: StaffSession) => apiRequest<StoreSettingsView>("/settings/store", auth(s));
export const saveStoreSettings = (s: StaffSession, r: StoreSettingsRequest) => put<StoreSettingsView>(s, "/settings/store", r);

export const getInventorySettings = (s: StaffSession) => apiRequest<InventoryView>("/settings/inventory", auth(s));
export const saveInventorySettings = (s: StaffSession, r: { blockWhenInsufficient: boolean; version?: number }) =>
  put<InventoryView>(s, "/settings/inventory", r);

export const getEmailSettings = (s: StaffSession) => apiRequest<EmailView>("/settings/email", auth(s));
export const saveEmailSettings = (s: StaffSession, r: { enabled: boolean; staffCopyAddress?: string | null; version?: number }) =>
  put<EmailView>(s, "/settings/email", r);
export const saveEmailTemplate = (s: StaffSession, type: string, r: TemplateRequest) => put<EmailView>(s, `/settings/email/templates/${type}`, r);
export const resetEmailTemplate = (s: StaffSession, type: string) =>
  apiRequest<EmailView>(`/settings/email/templates/${type}`, { ...auth(s), method: "DELETE" });
export const previewEmailTemplate = (s: StaffSession, type: string, r: TemplateRequest) =>
  post<{ subject: string; body: string }>(s, `/settings/email/templates/${type}/preview`, r);

export const getNotificationSettings = (s: StaffSession) => apiRequest<NotificationsView>("/settings/notifications", auth(s));
export const saveNotificationSettings = (s: StaffSession, r: NotificationsRequest) => put<NotificationsView>(s, "/settings/notifications", r);
export const sendTestSms = (s: StaffSession, phone: string) => post<Outcome>(s, "/settings/notifications/test-sms", { phone });

export const getPayrollSettings = (s: StaffSession) => apiRequest<PayrollView>("/settings/payroll", auth(s));
export const savePayrollSettings = (s: StaffSession, r: PayrollRequest) => put<PayrollView>(s, "/settings/payroll", r);

export const getSettingsAccess = (s: StaffSession) => apiRequest<GrantsView>("/settings/access", auth(s));
export const setSettingsAccess = (s: StaffSession, userId: string, permissions: string[]) =>
  put<UserGrants>(s, `/settings/access/users/${userId}`, { permissions });

/** One staff member on Settings → Access. firstName, lastName, employeeNumber and department come from the linked HR record. */
export type AccessStaffRow = {
  userId: string;
  name: string;
  firstName: string | null;
  lastName: string | null;
  employeeNumber: string | null;
  email: string | null;
  phone: string;
  role: string;
  active: boolean;
  departmentId: string | null;
  departmentName: string | null;
  permissions: string[];
};
export type AccessStaffFilters = {
  q?: string;
  role?: string;
  status?: "" | "ACTIVE" | "INACTIVE";
  departmentId?: string;
  access?: "" | "GRANTED" | "NONE";
  page?: number;
  size?: number;
};
export type AccessStaffPage = {
  items: AccessStaffRow[];
  page: number;
  size: number;
  total: number;
  roles: { value: string; label: string }[];
  departments: { value: string; label: string }[];
};

/** Staff searched and filtered on the server, one page at a time (never the whole list). */
export function searchAccessStaff(s: StaffSession, filters: AccessStaffFilters): Promise<AccessStaffPage> {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(filters)) {
    if (value !== undefined && value !== null && value !== "") params.set(key, String(value));
  }
  const query = params.toString();
  return apiRequest<AccessStaffPage>(`/settings/access/staff${query ? `?${query}` : ""}`, auth(s));
}

/** "settings.payroll.manage" → { section: "payroll", level: "manage" } */
export function parsePermission(code: string): { section: string; level: "view" | "manage" } {
  const [, section, level] = code.split(".");
  return { section, level: level === "manage" ? "manage" : "view" };
}

/** Sending a secret: blank means "keep the saved one". */
export const secretOrNull = (value: string) => (value.trim() === "" ? null : value.trim());
