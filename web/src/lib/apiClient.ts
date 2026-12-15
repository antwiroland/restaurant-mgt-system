import { TABLE_ACCESS_HEADER, guardedTableToken, loadTableAccess, saveTableAccess, singleFlight } from "@/features/tables/tableAccess";

export type TokenPair = { accessToken: string; refreshToken: string; expiresAtEpochMs: number };

export type StaffRole = "ADMIN" | "MANAGER" | "CASHIER" | "CUSTOMER" | "RIDER" | "HR" | "CHEF" | "STORE";

export type StaffUser = {
  id: string;
  name: string;
  role: StaffRole;
};

export type StaffSession = TokenPair & {
  user: StaffUser;
};

export type TableRecord = {
  id: string;
  number: string;
  capacity: number;
  zone: string;
  status: "AVAILABLE" | "OCCUPIED" | "RESERVED" | "CLOSED";
  qrToken: string;
  branchId?: string;
  branchName?: string;
};

export type TableQrRecord = {
  tableId: string;
  tableNumber: string;
  qrToken: string;
  qrUrl: string;
};

export type TableBillRecord = {
  tableId: string;
  tableNumber: string;
  tableStatus: TableRecord["status"];
  activeOrderCount: number;
  totalOrdered: string;
  totalPaid: string;
  outstandingTotal: string;
};

export type PublicOrderTrackingRecord = {
  orderId: string;
  tableNumber: string;
  status: OrderRecord["status"];
  notes?: string;
  cancelReason?: string;
  createdAt: string;
  updatedAt: string;
  /** Order total and what has been paid on it so far. */
  total?: string;
  amountPaid?: string;
};

export type BranchRecord = {
  id: string;
  code: string;
  name: string;
  active: boolean;
};

export type UserRecord = {
  id: string;
  name: string;
  phone: string;
  email?: string;
  role: StaffRole;
  active: boolean;
  branchId?: string;
  branchName?: string;
};

export type AuditRecord = {
  id?: string;
  actorId: string;
  actorName?: string;
  action: string;
  entityType?: string;
  entityId?: string;
  ipAddress?: string;
  createdAt: string;
  metadata: string;
};

export type AnalyticsRevenuePoint = {
  bucket: string;
  revenue: string;
};

export type AnalyticsRevenueRecord = {
  points: AnalyticsRevenuePoint[];
};

export type AnalyticsTopItemRecord = {
  itemName: string;
  quantitySold: number;
  revenue: string;
};

/** The API sends top items as `{ name }`; the UI reads `itemName`. Accept both. */
function normalizeTopItems(rows: Array<AnalyticsTopItemRecord & { name?: string }> | undefined): AnalyticsTopItemRecord[] {
  return (rows ?? []).map((row) => ({ ...row, itemName: row.itemName ?? row.name ?? "" }));
}

export type AnalyticsPeakHourRecord = {
  hour: number;
  orders: number;
};

export type AnalyticsAverageOrderValueRecord = {
  averageOrderValue: string;
  orderCount: number;
};

export type AnalyticsBranchPerformanceRecord = {
  branchId: string;
  branchCode: string;
  branchName: string;
  revenue: string;
  orderCount: number;
  averageOrderValue: string;
};

export type AnalyticsPaymentMethodRecord = {
  method: PaymentMethod;
  revenue: string;
  paymentCount: number;
};

export type AnalyticsOrderTypeRecord = {
  type: "DINE_IN" | "PICKUP" | "DELIVERY";
  revenue: string;
  orderCount: number;
};

export type AnalyticsOrderStatusRecord = {
  status: "PENDING" | "CONFIRMED" | "PREPARING" | "READY" | "OUT_FOR_DELIVERY" | "DELIVERED" | "COMPLETED" | "CANCELLED";
  orderCount: number;
};

export type AnalyticsOverviewRecord = {
  totalRevenue: string;
  paidOrderCount: number;
  averageOrderValue: string;
  repeatCustomers: number;
  revenue: AnalyticsRevenueRecord;
  topItems: AnalyticsTopItemRecord[];
  peakHours: AnalyticsPeakHourRecord[];
  branches: AnalyticsBranchPerformanceRecord[];
  paymentMethods: AnalyticsPaymentMethodRecord[];
  orderTypes: AnalyticsOrderTypeRecord[];
  orderStatuses: AnalyticsOrderStatusRecord[];
};

export type ReservationStatus =
  | "PENDING_PAYMENT"
  | "PENDING"
  | "CONFIRMED"
  | "SEATED"
  | "COMPLETED"
  | "NO_SHOW"
  | "CANCELLED";

export type DepositStatus = "NONE" | "DUE" | "PAID" | "APPLIED" | "REFUNDED" | "RETAINED" | "PARTIALLY_REFUNDED";

/** What cancelling now would do with the deposit. */
export type CancellationQuote = {
  free: boolean;
  refund: number;
  fee: number;
  kept: number;
  owed: number;
};

/** A reservation's deposit, computed by the server from its ledger. */
export type DepositView = {
  required: number;
  status: DepositStatus;
  paid: number;
  held: number;
  applied: number;
  refunded: number;
  retained: number;
  outstanding: number;
  payBy?: string | null;
  deductible: boolean;
  /** Money still held on a closed booking that has to be handed back. */
  refundDue: boolean;
  policy: string;
  ifCancelledNow?: CancellationQuote | null;
};

export type DepositLedgerLine = {
  type: "DEPOSIT_RECEIVED" | "DEPOSIT_APPLIED" | "DEPOSIT_REFUNDED" | "FEE_RETAINED" | "FEE_OUTSTANDING" | "FEE_WAIVED";
  amount: number;
  paymentId?: string | null;
  orderId?: string | null;
  note?: string | null;
  at: string;
};

export type DepositPolicy = {
  paymentMode: "NONE" | "OPTIONAL" | "REQUIRED";
  deposit: number;
  deductible: boolean;
  paymentHoldMins: number;
  policy: string;
};

export type DepositFeeType = "NONE" | "FIXED" | "PERCENT_OF_DEPOSIT";

export type ReservationPaymentSettings = {
  paymentMode: "NONE" | "OPTIONAL" | "REQUIRED";
  depositType: "FIXED" | "PER_GUEST";
  depositAmount: number;
  minPartySize: number;
  paymentHoldMins: number;
  depositDeductible: boolean;
  freeCancelWindowMins: number;
  refundWithinWindow: boolean;
  lateCancelFeeType: DepositFeeType;
  lateCancelFeeValue: number;
  noShowFeeType: DepositFeeType;
  noShowFeeValue: number;
  shortfallPolicy: "WAIVE" | "RECORD_OUTSTANDING";
};

export type ReservationPaymentSettingsRecord = {
  id: string;
  branchId?: string | null;
  settings: ReservationPaymentSettings;
  policy: string;
  updatedAt?: string | null;
};

export type DepositReport = {
  from: string;
  to: string;
  received: number;
  applied: number;
  refunded: number;
  retained: number;
  outstanding: number;
  waived: number;
  depositsReceived: number;
};

export type DepositApplyResult = {
  reservationId: string;
  reference: string;
  applied: number;
  refunded: number;
  orderOutstanding: number;
};

export type ReservationRecord = {
  id: string;
  tableId: string;
  tableNumber: string;
  customerName?: string;
  customerPhone?: string;
  partySize: number;
  reservedAt: string;
  durationMins: number;
  status: ReservationStatus;
  notes?: string;
  /** Non-secret label, e.g. "R-7KQ4M2". */
  reference?: string;
  /** "RSV-XXXXX-XXXXX": only returned to whoever just booked and to the signed-in owner. */
  manageCode?: string | null;
  cancelledAt?: string | null;
  depositRequired?: number;
  depositStatus?: DepositStatus;
  /** PENDING_PAYMENT only: the booking is released if the deposit is not paid by then. */
  paymentDueBy?: string | null;
};

/** What the holder of a reservation code sees (no internal ids; phone masked). */
export type PublicReservationView = {
  reference: string;
  status: ReservationStatus;
  reservedAt: string;
  durationMins: number;
  partySize: number;
  tableNumber: string;
  tableZone?: string | null;
  customerName: string;
  customerPhoneMasked: string;
  notes?: string | null;
  cancellable: boolean;
  cancelledAt?: string | null;
  deposit?: DepositView | null;
};

export type OverrideActionType = "DISCOUNT" | "VOID" | "REFUND";

export type PinVerifyResponse = {
  overrideToken: string;
  expiresIn: number;
  actionType: OverrideActionType;
  lockedUntil?: string;
};

/** RESERVATION_DEPOSIT: part of a bill settled from the guest's reservation deposit (no money moves). */
export type PaymentMethod = "MOBILE_MONEY" | "CARD" | "CASH" | "RESERVATION_DEPOSIT";
export type PaymentStatus = "INITIATED" | "PENDING" | "SUCCESS" | "FAILED" | "REFUNDED" | "VOIDED" | "PAYMENT_PENDING";

export type PaymentRecord = {
  id: string;
  orderId: string;
  amount: string;
  currency: string;
  method: PaymentMethod;
  status: PaymentStatus;
  paystackReference?: string;
  authorizationUrl?: string;
  momoPhone?: string;
  providerMessage?: string;
  paidAt?: string;
  createdAt: string;
};

export type PaymentInitiateRecord = {
  paymentId: string;
  status: PaymentStatus;
  paystackReference?: string;
  authorizationUrl?: string;
  message?: string;
  /** CASH only: change to hand back. */
  changeDue?: string | number | null;
};

export type ReceiptRecord = {
  receiptNumber: string;
  paymentId: string;
  orderId: string;
  subtotal: string;
  total: string;
  currency: string;
  paymentMethod: PaymentMethod;
  paidAt?: string;
  discountTotal?: string;
  deliveryFee?: string;
  serviceCharge?: string;
  taxTotal?: string;
  taxInclusive?: boolean;
  taxLines?: TaxLineRecord[];
  tipAmount?: string;
  amountPaid?: string;
  refundedAmount?: string;
};

export type ShiftStatus = "OPEN" | "CLOSED";

export type ShiftRecord = {
  id: string;
  cashierUserId: string;
  cashierName: string;
  branchId?: string;
  branchName?: string;
  status: ShiftStatus;
  openingCash: string;
  closingCash?: string;
  /** For an open shift: the live figure so far. For a closed one: as at closing. */
  expectedCash?: string;
  variance?: string;
  notes?: string;
  openedAt: string;
  closedAt?: string;
};

export type TableScanRecord = {
  tableId: string;
  tableNumber: string;
  status: "AVAILABLE" | "OCCUPIED" | "RESERVED" | "CLOSED";
  /** Another party's orders are open at the table: the guest must enter the phone number on them first. */
  requiresVerification?: boolean;
};

export type MenuItemRecord = {
  id: string;
  categoryId: string;
  categoryName: string;
  name: string;
  description?: string;
  price: string;
  imageUrl?: string;
  /** On the menu: switched on, and not sold out at every branch. */
  available: boolean;
  active: boolean;
  /** Branches where an ingredient has run out. */
  soldOutBranchIds?: (string | null)[];
  /** From the category: beverages can be ordered at any time, outside the dining courses. */
  beverage?: boolean;
};

export type CategoryRecord = {
  id: string;
  name: string;
  description?: string;
  displayOrder: number;
  active: boolean;
  /** Beverages skip dining course holds and go straight to the bar. */
  beverage?: boolean;
  /** Where the category is prepared (e.g. KITCHEN, BAR); empty means the main kitchen. */
  kitchenStation?: string | null;
};

export type CategoryPayload = {
  name: string;
  description?: string;
  displayOrder: number;
  active: boolean;
  beverage?: boolean;
  kitchenStation?: string;
};

export type MenuModifierOptionRecord = {
  id: string;
  name: string;
  priceDelta: string;
};

export type MenuModifierGroupRecord = {
  id: string;
  name: string;
  selectionType: "SINGLE" | "MULTIPLE";
  required: boolean;
  minSelect?: number;
  maxSelect?: number;
  options: MenuModifierOptionRecord[];
};

export type ModifierGroupUpsertRequest = {
  name: string;
  selectionType: "SINGLE" | "MULTIPLE";
  required: boolean;
  minSelect?: number;
  maxSelect?: number;
  displayOrder: number;
  active?: boolean;
};

export type ModifierOptionUpsertRequest = {
  name: string;
  priceDelta: number;
  displayOrder: number;
  active?: boolean;
};

export type PromoDiscountType = "PERCENTAGE" | "FLAT" | "FREE_DELIVERY";
export type OrderChannelName = "POS" | "WEB" | "MOBILE" | "QR";

export type PromoCodeRecord = {
  id: string;
  code: string;
  description?: string;
  discountType: PromoDiscountType;
  discountValue: string;
  minOrderAmount: string;
  maxDiscount?: string;
  expiryDate?: string;
  usageLimit?: number;
  usageCount: number;
  active: boolean;
  createdAt: string;
  startsAt?: string | null;
  perCustomerLimit?: number | null;
  /** Empty = every channel. */
  channels?: OrderChannelName[];
  branchIds?: string[];
  menuItemIds?: string[];
  categoryIds?: string[];
  customerSpecific?: boolean;
  customerPhones?: string[];
  redemptionCount?: number;
  /** Item discounts plus delivery fees waived, for live redemptions. */
  discountGiven?: string;
};

export type PromoCodeUpsertRequest = {
  code: string;
  description?: string;
  discountType: PromoDiscountType;
  discountValue: number;
  minOrderAmount: number;
  maxDiscount?: number;
  expiryDate?: string;
  usageLimit?: number;
  active: boolean;
  startsAt?: string;
  perCustomerLimit?: number;
  channels?: OrderChannelName[];
  branchIds?: string[];
  menuItemIds?: string[];
  categoryIds?: string[];
  customerSpecific?: boolean;
  customerPhones?: string[];
};

export type PromoReport = {
  from: string;
  to: string;
  totalUses: number;
  totalDiscount: string;
  totalDeliveryFeeWaived: string;
  codes: { promoCodeId: string; code: string; uses: number; reversed: number; discountTotal: string; deliveryFeeWaived: string }[];
};

export async function getPromoReport(session: StaffSession, from: string, to: string): Promise<PromoReport> {
  const params = new URLSearchParams({ from, to });
  return apiRequest<PromoReport>(`/promotions/codes/report?${params}`, { token: session.accessToken });
}

export type OrderItemRecord = {
  id: string;
  menuItemId: string;
  participantId?: string;
  name: string;
  price: string;
  quantity: number;
  notes?: string;
  modifiers?: { id: string; groupName: string; optionName: string; priceDelta: string }[];
};

export type OrderRecord = {
  id: string;
  customerUserId?: string;
  customerName?: string | null;
  customerPhone?: string | null;
  channel?: "POS" | "WEB" | "MOBILE" | "QR" | null;
  /** "TRK-XXXX-XXXX" for pickup/delivery orders. */
  trackingCode?: string | null;
  type: "DINE_IN" | "PICKUP" | "DELIVERY";
  /** HELD: a dining course waiting for staff to release it to the kitchen (already on the table's bill). */
  status: "PENDING" | "CONFIRMED" | "PREPARING" | "READY" | "OUT_FOR_DELIVERY" | "DELIVERED" | "COMPLETED" | "CANCELLED" | "VOIDED" | "HELD";
  tableId?: string;
  tableNumber?: string;
  deliveryAddress?: string;
  pickupCode?: string;
  /** Name and phone a QR guest left with their order. */
  guestName?: string | null;
  guestPhone?: string | null;
  notes?: string;
  cancelReason?: string;
  subtotal: string;
  total: string;
  createdAt: string;
  items: OrderItemRecord[];
  branchId?: string;
  branchName?: string;
  promoCode?: string | null;
  promoDiscount?: string;
  offerDiscount?: string;
  loyaltyPointsRedeemed?: number;
  loyaltyDiscount?: string;
  manualDiscount?: string;
  deliveryFee?: string;
  deliveryFeeWaived?: string;
  discountTotal?: string;
  voidedAt?: string | null;
  deliveryZoneId?: string | null;
  riderUserId?: string | null;
  serviceCharge?: string;
  taxTotal?: string;
  taxInclusive?: boolean;
  tipAmount?: string;
  taxLines?: TaxLineRecord[];
  groupSessionId?: string | null;
  diningOrderId?: string | null;
  pickupTime?: string | null;
  estimatedDeliveryTime?: string | null;
  /** Send back when editing the items; an edit made on an out-of-date copy is refused (409). */
  editVersion?: number;
};

export type TaxLineRecord = { code: string; name: string; rate: string; amount: string };

export type GroupParticipantRecord = {
  participantId: string;
  userId?: string;
  displayName: string;
};

export type GroupSessionRecord = {
  sessionId: string;
  sessionCode: string;
  status: "OPEN" | "COMPLETED" | "CANCELLED";
  hostUserId?: string;
  hostParticipantId: string;
};

export type GroupViewRecord = {
  sessionId: string;
  sessionCode: string;
  status: "OPEN" | "COMPLETED" | "CANCELLED";
  groupTotal: string;
  orderId?: string | null;
  hostUserId?: string;
  participants: {
    participantId: string;
    userId?: string;
    displayName: string;
    subtotal: string;
    items: {
      itemId: string;
      menuItemId: string;
      name: string;
      /** Unit price including the chosen modifiers. */
      price: string;
      quantity: number;
      notes?: string;
      modifiers?: { id: string; groupName: string; optionName: string; priceDelta: string }[];
    }[];
  }[];
};

export type KdsOrderCard = {
  orderId: string;
  /** Pickups are handed over at the counter with the customer's code, not from the KDS. */
  orderType?: "DINE_IN" | "PICKUP" | "DELIVERY";
  tableNumber: string;
  branchName?: string;
  status: "PENDING" | "CONFIRMED" | "PREPARING" | "READY";
  notes?: string;
  createdAt: string;
  items: { id?: string; name: string; quantity: number; notes?: string; modifiers: string[]; ready?: boolean }[];
  /** The station preparing this ticket (e.g. BAR); empty means the main kitchen. */
  kitchenStation?: string | null;
  /** Course dining: the course of this ticket and who released it to the kitchen. */
  courseName?: string | null;
  diningOrderId?: string | null;
  diningOrderCourseId?: string | null;
  releasedByName?: string | null;
  releasedAt?: string | null;
  /** Items changed after the order was placed: how many times, when last, and what changed. */
  editVersion?: number;
  changedAt?: string | null;
  changeSummary?: string | null;
};

export type KdsBoardRecord = {
  columns: Record<"PENDING" | "CONFIRMED" | "PREPARING" | "READY", KdsOrderCard[]>;
};

type AuthResponse = {
  accessToken: string;
  refreshToken: string;
  expiresIn: number;
  user: StaffUser;
};

type RefreshResponse = {
  accessToken: string;
  expiresIn: number;
};

type RegisterResponse = {
  id: string;
  name: string;
  phone: string;
  role: StaffRole;
  accessToken: string;
  refreshToken: string;
};

type RequestOptions = {
  method?: "GET" | "POST" | "PUT" | "PATCH" | "DELETE";
  body?: unknown;
  token?: string;
  headers?: Record<string, string>;
};

export const API_PREFIX = "/api/rm";

export function withRetryAfterRefresh(statusCode: number): boolean {
  return statusCode === 401;
}

async function parseResponse<T>(response: Response): Promise<T> {
  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  if (!text) {
    return undefined as T;
  }

  try {
    return JSON.parse(text) as T;
  } catch {
    return text as T;
  }
}

export async function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const headers = new Headers();
  if (options.body !== undefined) {
    headers.set("Content-Type", "application/json");
  }
  if (options.token) {
    headers.set("Authorization", `Bearer ${options.token}`);
  }
  for (const [name, value] of Object.entries(options.headers ?? {})) {
    headers.set(name, value);
  }
  // Guest table pages: the server only answers with the access token issued after the phone number was checked.
  const tableToken = guardedTableToken(path, options.body);
  if (tableToken && !headers.has(TABLE_ACCESS_HEADER)) {
    const access = loadTableAccess(tableToken);
    if (access) headers.set(TABLE_ACCESS_HEADER, access);
  }

  const response = await fetch(`${API_PREFIX}${path}`, {
    method: options.method ?? "GET",
    headers,
    body: options.body === undefined ? undefined : JSON.stringify(options.body),
    cache: "no-store",
  });

  if (!response.ok) {
    const payload = await parseResponse<{ message?: string } | undefined>(response).catch(() => undefined);
    // `status` lets callers tell a conflict (409) from other failures; the message stays the server's.
    throw Object.assign(new Error(payload?.message ?? `Request failed with status ${response.status}`), {
      status: response.status,
    });
  }

  return parseResponse<T>(response);
}

export async function loginStaff(phone: string, password: string): Promise<StaffSession> {
  const response = await apiRequest<AuthResponse>("/auth/login", {
    method: "POST",
    body: { phone, password },
  });

  return {
    accessToken: response.accessToken,
    refreshToken: response.refreshToken,
    expiresAtEpochMs: Date.now() + response.expiresIn * 1000,
    user: response.user,
  };
}

export async function refreshStaffSession(refreshToken: string): Promise<TokenPair> {
  const response = await apiRequest<RefreshResponse>("/auth/refresh", {
    method: "POST",
    body: { refreshToken },
  });

  return {
    accessToken: response.accessToken,
    // Backend refresh returns only a new access token; keep current refresh token.
    refreshToken,
    expiresAtEpochMs: Date.now() + response.expiresIn * 1000,
  };
}

export async function registerUser(payload: {
  name: string;
  phone: string;
  email?: string;
  password: string;
}): Promise<{ id: string; name: string; phone: string; role: StaffRole }> {
  const response = await apiRequest<RegisterResponse>("/auth/register", {
    method: "POST",
    body: payload,
  });
  return { id: response.id, name: response.name, phone: response.phone, role: response.role };
}

export async function logoutStaff(session: StaffSession): Promise<void> {
  await apiRequest<void>("/auth/logout", {
    method: "POST",
    token: session.accessToken,
    body: { refreshToken: session.refreshToken },
  });
}

export async function getUsers(session: StaffSession): Promise<UserRecord[]> {
  return apiRequest<UserRecord[]>("/users", { token: session.accessToken });
}

export async function assignUserRole(
  session: StaffSession,
  userId: string,
  payload: { role: StaffRole; branchId?: string },
): Promise<UserRecord> {
  return apiRequest<UserRecord>(`/users/${userId}/role`, {
    method: "PATCH",
    token: session.accessToken,
    body: payload,
  });
}

export async function setUserPin(
  session: StaffSession,
  userId: string,
  pin: string,
): Promise<void> {
  return apiRequest<void>(`/users/${userId}/pin`, {
    method: "POST",
    token: session.accessToken,
    body: { pin },
  });
}

export async function getOrders(session: StaffSession): Promise<OrderRecord[]> {
  return apiRequest<OrderRecord[]>("/orders", { token: session.accessToken });
}

export async function getBranches(session: StaffSession): Promise<BranchRecord[]> {
  return apiRequest<BranchRecord[]>("/branches", { token: session.accessToken });
}

export async function createBranch(
  session: StaffSession,
  payload: { code: string; name: string; active: boolean },
): Promise<BranchRecord> {
  return apiRequest<BranchRecord>("/branches", {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function updateBranch(
  session: StaffSession,
  id: string,
  payload: { code: string; name: string; active: boolean },
): Promise<BranchRecord> {
  return apiRequest<BranchRecord>(`/branches/${id}`, {
    method: "PUT",
    token: session.accessToken,
    body: payload,
  });
}

export async function getActiveShifts(session: StaffSession): Promise<ShiftRecord[]> {
  return apiRequest<ShiftRecord[]>("/shifts/active", { token: session.accessToken });
}

export type CashMovementType = "PAY_IN" | "PAY_OUT";

export type CashMovementRecord = {
  id: string;
  type: CashMovementType;
  amount: string;
  reason: string;
  createdBy: string;
  createdByName?: string | null;
  createdAt: string;
};

/** Expected cash = opening + cash sales - cash refunds + pay-ins - pay-outs. */
export type ShiftDetailRecord = {
  shift: ShiftRecord;
  cashSalesCount: number;
  cashSales: string;
  cashRefundsCount: number;
  cashRefunds: string;
  payIns: string;
  payOuts: string;
  expectedCash: string;
  movements: CashMovementRecord[];
};

/** Shifts opened in a period (default the last 30 days), newest first. */
export async function getShiftHistory(
  session: StaffSession,
  params?: { from?: string; to?: string; branchId?: string; cashierId?: string },
): Promise<ShiftRecord[]> {
  const query = new URLSearchParams();
  Object.entries(params ?? {}).forEach(([key, value]) => {
    if (value) query.set(key, value);
  });
  const suffix = query.toString() ? `?${query}` : "";
  return apiRequest<ShiftRecord[]>(`/shifts${suffix}`, { token: session.accessToken });
}

export async function getShiftDetail(session: StaffSession, shiftId: string): Promise<ShiftDetailRecord> {
  return apiRequest<ShiftDetailRecord>(`/shifts/${shiftId}`, { token: session.accessToken });
}

export async function addCashMovement(
  session: StaffSession,
  shiftId: string,
  payload: { type: CashMovementType; amount: number; reason: string },
): Promise<ShiftDetailRecord> {
  return apiRequest<ShiftDetailRecord>(`/shifts/${shiftId}/movements`, { method: "POST", token: session.accessToken, body: payload });
}

export async function openShift(
  session: StaffSession,
  payload: { openingCash: number; branchId?: string; notes?: string },
): Promise<ShiftRecord> {
  return apiRequest<ShiftRecord>("/shifts/open", {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function closeShift(
  session: StaffSession,
  shiftId: string,
  payload: { closingCash: number; notes?: string },
): Promise<ShiftRecord> {
  return apiRequest<ShiftRecord>(`/shifts/${shiftId}/close`, {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function getKdsBoard(session: StaffSession, branchId?: string, station?: string): Promise<KdsBoardRecord> {
  const params = new URLSearchParams();
  if (branchId) params.set("branchId", branchId);
  if (station) params.set("station", station);
  const query = params.toString() ? `?${params.toString()}` : "";
  return apiRequest<KdsBoardRecord>(`/kds/board${query}`, { token: session.accessToken });
}

/**
 * Handing a READY pickup over (COMPLETED) needs the customer's pickup code; admins and managers may leave it out.
 */
export async function updateOrderStatus(
  session: StaffSession,
  orderId: string,
  status: OrderRecord["status"],
  pickupCode?: string,
): Promise<OrderRecord> {
  return apiRequest<OrderRecord>(`/orders/${orderId}/status`, {
    method: "PATCH",
    token: session.accessToken,
    body: pickupCode ? { status, pickupCode } : { status },
  });
}

export async function getTables(session: StaffSession): Promise<TableRecord[]> {
  return apiRequest<TableRecord[]>("/tables", { token: session.accessToken });
}

export async function createTable(
  session: StaffSession,
  payload: { number: string; capacity: number; zone?: string; branchId?: string },
): Promise<TableRecord> {
  return apiRequest<TableRecord>("/tables", {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function updateTable(
  session: StaffSession,
  tableId: string,
  payload: { number: string; capacity: number; zone?: string; branchId?: string },
): Promise<TableRecord> {
  return apiRequest<TableRecord>(`/tables/${tableId}`, {
    method: "PUT",
    token: session.accessToken,
    body: payload,
  });
}

export async function deleteTable(session: StaffSession, tableId: string): Promise<void> {
  return apiRequest<void>(`/tables/${tableId}`, {
    method: "DELETE",
    token: session.accessToken,
  });
}

export async function updateTableStatus(
  session: StaffSession,
  tableId: string,
  status: TableRecord["status"],
): Promise<TableRecord> {
  return apiRequest<TableRecord>(`/tables/${tableId}/status`, {
    method: "PATCH",
    token: session.accessToken,
    body: { status },
  });
}

export async function getTableQr(session: StaffSession, tableId: string): Promise<TableQrRecord> {
  return apiRequest<TableQrRecord>(`/tables/${tableId}/qr`, { token: session.accessToken });
}

export type TablePublicStatusView = {
  /** Present on backends that include it (used for guest reservations). */
  id?: string;
  number: string;
  capacity: number;
  zone: string | null;
  status: TableRecord["status"];
};

export async function getPublicTableStatus(): Promise<TablePublicStatusView[]> {
  return apiRequest<TablePublicStatusView[]>("/tables/public");
}

/** One paid pickup order on the public status board: its short number and status, nothing else. */
export type OrderPublicStatusView = {
  orderNumber: string;
  type: "PICKUP" | "DELIVERY";
  status: "CONFIRMED" | "PREPARING" | "READY";
  updatedAt: string;
};

export async function getPublicOrderStatus(): Promise<OrderPublicStatusView[]> {
  return apiRequest<OrderPublicStatusView[]>("/orders/public/status");
}

export async function getTableScan(tableToken: string): Promise<TableScanRecord> {
  return apiRequest<TableScanRecord>("/tables/scan", {
    method: "POST",
    body: { qrToken: tableToken },
  });
}

export type TableAccessGrant = {
  accessToken: string;
  expiresAt: string;
  tableNumber: string;
  joinedExistingSession: boolean;
};

/**
 * Enters the guest's phone number for a table. On success the access token is kept on this device for the table's
 * pages. A number that does not match an occupied table fails with 403 and the generic "Table Occupied" message.
 */
export async function verifyTableAccess(tableToken: string, phone: string): Promise<TableAccessGrant> {
  // One request per table and number at a time: repeated calls while it runs share its answer.
  return singleFlight(`${tableToken}|${phone.replace(/\s+/g, "")}`, async () => {
    const grant = await apiRequest<TableAccessGrant>(`/tables/public/${encodeURIComponent(tableToken)}/access`, {
      method: "POST",
      body: { phone },
    });
    saveTableAccess(tableToken, grant.accessToken, grant.expiresAt);
    return grant;
  });
}

export async function getPublicMenuItems(): Promise<MenuItemRecord[]> {
  return apiRequest<MenuItemRecord[]>("/menu/items");
}

export async function getMenuItemModifiers(menuItemId: string): Promise<MenuModifierGroupRecord[]> {
  return apiRequest<MenuModifierGroupRecord[]>(`/menu/items/${menuItemId}/modifiers`);
}

export async function createMenuModifierGroup(
  session: StaffSession,
  menuItemId: string,
  payload: ModifierGroupUpsertRequest,
): Promise<MenuModifierGroupRecord> {
  return apiRequest<MenuModifierGroupRecord>(`/menu/items/${menuItemId}/modifiers`, {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function updateMenuModifierGroup(
  session: StaffSession,
  menuItemId: string,
  groupId: string,
  payload: ModifierGroupUpsertRequest,
): Promise<MenuModifierGroupRecord> {
  return apiRequest<MenuModifierGroupRecord>(`/menu/items/${menuItemId}/modifiers/${groupId}`, {
    method: "PUT",
    token: session.accessToken,
    body: payload,
  });
}

export async function deleteMenuModifierGroup(session: StaffSession, menuItemId: string, groupId: string): Promise<void> {
  return apiRequest<void>(`/menu/items/${menuItemId}/modifiers/${groupId}`, {
    method: "DELETE",
    token: session.accessToken,
  });
}

export async function createMenuModifierOption(
  session: StaffSession,
  menuItemId: string,
  groupId: string,
  payload: ModifierOptionUpsertRequest,
): Promise<MenuModifierOptionRecord> {
  return apiRequest<MenuModifierOptionRecord>(`/menu/items/${menuItemId}/modifiers/${groupId}/options`, {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function updateMenuModifierOption(
  session: StaffSession,
  menuItemId: string,
  groupId: string,
  optionId: string,
  payload: ModifierOptionUpsertRequest,
): Promise<MenuModifierOptionRecord> {
  return apiRequest<MenuModifierOptionRecord>(`/menu/items/${menuItemId}/modifiers/${groupId}/options/${optionId}`, {
    method: "PUT",
    token: session.accessToken,
    body: payload,
  });
}

export async function deleteMenuModifierOption(
  session: StaffSession,
  menuItemId: string,
  groupId: string,
  optionId: string,
): Promise<void> {
  return apiRequest<void>(`/menu/items/${menuItemId}/modifiers/${groupId}/options/${optionId}`, {
    method: "DELETE",
    token: session.accessToken,
  });
}

export async function getPromoCodes(session: StaffSession): Promise<PromoCodeRecord[]> {
  return apiRequest<PromoCodeRecord[]>("/promotions/codes", { token: session.accessToken });
}

export async function createPromoCode(
  session: StaffSession,
  payload: PromoCodeUpsertRequest,
): Promise<PromoCodeRecord> {
  return apiRequest<PromoCodeRecord>("/promotions/codes", {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function updatePromoCode(
  session: StaffSession,
  id: string,
  payload: PromoCodeUpsertRequest,
): Promise<PromoCodeRecord> {
  return apiRequest<PromoCodeRecord>(`/promotions/codes/${id}`, {
    method: "PUT",
    token: session.accessToken,
    body: payload,
  });
}

export async function updatePromoCodeStatus(
  session: StaffSession,
  id: string,
  active: boolean,
): Promise<PromoCodeRecord> {
  return apiRequest<PromoCodeRecord>(`/promotions/codes/${id}/status`, {
    method: "PATCH",
    token: session.accessToken,
    body: { active },
  });
}

export async function createPublicDineInOrder(payload: {
  tableToken: string;
  notes?: string;
  guestName?: string;
  guestPhone?: string;
  items: { menuItemId: string; quantity: number; notes?: string; modifierOptionIds?: string[] }[];
}): Promise<OrderRecord> {
  return apiRequest<OrderRecord>("/orders/public/dine-in", {
    method: "POST",
    body: payload,
  });
}

export async function getMenuItems(session: StaffSession): Promise<MenuItemRecord[]> {
  return apiRequest<MenuItemRecord[]>("/menu/items", { token: session.accessToken });
}

export async function getMenuCategories(): Promise<CategoryRecord[]> {
  return apiRequest<CategoryRecord[]>("/menu/categories");
}

export async function createMenuCategory(
  session: StaffSession,
  payload: CategoryPayload,
): Promise<CategoryRecord> {
  return apiRequest<CategoryRecord>("/menu/categories", {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function updateMenuCategory(
  session: StaffSession,
  id: string,
  payload: CategoryPayload,
): Promise<CategoryRecord> {
  return apiRequest<CategoryRecord>(`/menu/categories/${id}`, {
    method: "PUT",
    token: session.accessToken,
    body: payload,
  });
}

export async function deleteMenuCategory(session: StaffSession, id: string): Promise<void> {
  return apiRequest<void>(`/menu/categories/${id}`, {
    method: "DELETE",
    token: session.accessToken,
  });
}

export async function createMenuItem(
  session: StaffSession,
  payload: {
    categoryId: string;
    name: string;
    description?: string;
    price: number;
    imageUrl?: string;
    available: boolean;
  },
): Promise<MenuItemRecord> {
  return apiRequest<MenuItemRecord>("/menu/items", {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function updateMenuItem(
  session: StaffSession,
  id: string,
  payload: {
    categoryId: string;
    name: string;
    description?: string;
    price: number;
    imageUrl?: string;
    available: boolean;
  },
): Promise<MenuItemRecord> {
  return apiRequest<MenuItemRecord>(`/menu/items/${id}`, {
    method: "PUT",
    token: session.accessToken,
    body: payload,
  });
}

export async function updateMenuItemAvailability(
  session: StaffSession,
  id: string,
  available: boolean,
): Promise<MenuItemRecord> {
  return apiRequest<MenuItemRecord>(`/menu/items/${id}/availability`, {
    method: "PATCH",
    token: session.accessToken,
    body: { available },
  });
}

export async function deleteMenuItem(session: StaffSession, id: string): Promise<void> {
  return apiRequest<void>(`/menu/items/${id}`, {
    method: "DELETE",
    token: session.accessToken,
  });
}

export async function createOrder(
  session: StaffSession,
  payload: {
    type: "DINE_IN" | "PICKUP" | "DELIVERY";
    tableId?: string;
    deliveryAddress?: string;
    notes?: string;
    promoCode?: string;
    deliveryZoneId?: string;
    tipAmount?: number;
    /** POS only: who the order is for. */
    customerName?: string;
    customerPhone?: string;
    items: { menuItemId: string; quantity: number; notes?: string; modifierOptionIds?: string[] }[];
  },
): Promise<OrderRecord> {
  return apiRequest<OrderRecord>("/orders", {
    method: "POST",
    token: session.accessToken,
    body: payload,
    // Lets the server tell web-storefront orders from mobile-app orders (promotions, reporting).
    headers: session.user.role === "CUSTOMER" ? { "X-Client-Channel": "WEB" } : undefined,
  });
}

export async function getOrderById(session: StaffSession, id: string): Promise<OrderRecord> {
  return apiRequest<OrderRecord>(`/orders/${id}`, { token: session.accessToken });
}

export async function cancelOrder(
  session: StaffSession,
  id: string,
  payload?: { reason?: string; overrideToken?: string },
): Promise<void> {
  return apiRequest<void>(`/orders/${id}`, {
    method: "DELETE",
    token: session.accessToken,
    body: payload,
  });
}

export async function getOrderByPickupCode(session: StaffSession, pickupCode: string): Promise<OrderRecord> {
  return apiRequest<OrderRecord>(`/orders/pickup/${encodeURIComponent(pickupCode)}`, { token: session.accessToken });
}

export async function getTableBill(session: StaffSession, tableId: string): Promise<TableBillRecord> {
  return apiRequest<TableBillRecord>(`/orders/dine-in/tables/${tableId}/bill`, { token: session.accessToken });
}

export async function getPublicTableBill(tableToken: string): Promise<TableBillRecord> {
  return apiRequest<TableBillRecord>(`/orders/public/dine-in/tables/${encodeURIComponent(tableToken)}/bill`);
}

export async function getPublicTableTracking(tableToken: string): Promise<PublicOrderTrackingRecord[]> {
  return apiRequest<PublicOrderTrackingRecord[]>(`/orders/public/dine-in/tables/${encodeURIComponent(tableToken)}/tracking`);
}

/** Why a table that owes money needs staff now (guests are never prompted). */
export type TablePaymentRisk = "NONE" | "SERVED_UNPAID" | "BILL_WAITING";

/** A table that still owes money. */
export type TablePaymentWatchRecord = {
  tableId: string;
  tableNumber: string;
  branchId?: string | null;
  branchName?: string | null;
  outstanding: string;
  openOrders: number;
  allServed: boolean;
  lastServedAt?: string | null;
  billRequestedAt?: string | null;
  firstOrderAt?: string | null;
  risk: TablePaymentRisk;
  minutesWaiting: number;
};

export async function getTablePaymentWatch(session: StaffSession, branchId?: string): Promise<TablePaymentWatchRecord[]> {
  return apiRequest<TablePaymentWatchRecord[]>(`/tables/payment-watch${branchId ? `?branchId=${encodeURIComponent(branchId)}` : ""}`, {
    token: session.accessToken,
  });
}

export type WalkoutReason = "WALKED_OUT" | "REFUSED_TO_PAY" | "OTHER";

export type WalkoutRecord = {
  id: string;
  tableId: string;
  tableNumber: string;
  branchName?: string | null;
  amountOwed: string;
  orderCount: number;
  reason: WalkoutReason;
  note?: string | null;
  orderTakenBy?: string | null;
  guestPhones?: string | null;
  recordedByName?: string | null;
  createdAt: string;
};

/** Manager: close out a table whose guests left without paying. */
export async function recordWalkout(session: StaffSession, tableId: string, payload: { reason: WalkoutReason; note?: string }): Promise<WalkoutRecord> {
  return apiRequest<WalkoutRecord>(`/tables/${tableId}/walkout`, { method: "POST", body: payload, token: session.accessToken });
}

export async function closeTableSession(session: StaffSession, tableId: string): Promise<void> {
  return apiRequest<void>(`/orders/dine-in/tables/${tableId}/close`, {
    method: "POST",
    token: session.accessToken,
  });
}

export async function reverseTableSession(session: StaffSession, tableId: string): Promise<void> {
  return apiRequest<void>(`/orders/dine-in/tables/${tableId}/reverse`, {
    method: "POST",
    token: session.accessToken,
  });
}

export async function createGroupSession(
  session: StaffSession,
  payload?: { displayName?: string },
): Promise<GroupSessionRecord> {
  return apiRequest<GroupSessionRecord>("/orders/group/sessions", {
    method: "POST",
    token: session.accessToken,
    body: payload ?? {},
  });
}

export async function joinGroupSession(
  session: StaffSession,
  code: string,
  payload?: { displayName?: string },
): Promise<{ sessionId: string; participantId: string; participants: GroupParticipantRecord[] }> {
  return apiRequest<{ sessionId: string; participantId: string; participants: GroupParticipantRecord[] }>(`/orders/group/sessions/${encodeURIComponent(code)}/join`, {
    method: "POST",
    token: session.accessToken,
    body: payload ?? {},
  });
}

export async function addGroupItems(
  session: StaffSession,
  code: string,
  payload: { participantId: string; items: { menuItemId: string; quantity: number; notes?: string; modifierOptionIds?: string[] }[] },
): Promise<GroupViewRecord> {
  return apiRequest<GroupViewRecord>(`/orders/group/sessions/${encodeURIComponent(code)}/items`, {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function updateGroupItem(
  session: StaffSession,
  code: string,
  itemId: string,
  payload: { quantity: number; notes?: string },
): Promise<GroupViewRecord> {
  return apiRequest<GroupViewRecord>(`/orders/group/sessions/${encodeURIComponent(code)}/items/${itemId}`, {
    method: "PATCH",
    token: session.accessToken,
    body: payload,
  });
}

export async function removeGroupItem(session: StaffSession, code: string, itemId: string): Promise<GroupViewRecord> {
  return apiRequest<GroupViewRecord>(`/orders/group/sessions/${encodeURIComponent(code)}/items/${itemId}`, {
    method: "DELETE",
    token: session.accessToken,
  });
}

export async function leaveGroupSession(session: StaffSession, code: string): Promise<void> {
  return apiRequest<void>(`/orders/group/sessions/${encodeURIComponent(code)}/leave`, {
    method: "POST",
    token: session.accessToken,
  });
}

export async function cancelGroupSession(session: StaffSession, code: string): Promise<GroupViewRecord> {
  return apiRequest<GroupViewRecord>(`/orders/group/sessions/${encodeURIComponent(code)}/cancel`, {
    method: "POST",
    token: session.accessToken,
  });
}

export async function getGroupSession(session: StaffSession, code: string): Promise<GroupViewRecord> {
  return apiRequest<GroupViewRecord>(`/orders/group/sessions/${encodeURIComponent(code)}`, { token: session.accessToken });
}

export async function finalizeGroupSession(
  session: StaffSession,
  code: string,
  payload: {
    type: "DINE_IN" | "PICKUP" | "DELIVERY";
    tableId?: string;
    tableToken?: string;
    deliveryAddress?: string;
    notes?: string;
  },
): Promise<OrderRecord> {
  return apiRequest<OrderRecord>(`/orders/group/sessions/${encodeURIComponent(code)}/finalize`, {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function getAuditEvents(
  session: StaffSession,
  params?: { action?: string; from?: string; to?: string },
): Promise<AuditRecord[]> {
  const query = new URLSearchParams();
  if (params?.action) query.set("action", params.action);
  if (params?.from) query.set("from", params.from);
  if (params?.to) query.set("to", params.to);
  const suffix = query.toString() ? `?${query.toString()}` : "";
  return apiRequest<AuditRecord[]>(`/audit${suffix}`, { token: session.accessToken });
}

export async function verifyManagerPin(
  session: StaffSession,
  payload: { pin: string; actionType: OverrideActionType },
): Promise<PinVerifyResponse> {
  return apiRequest<PinVerifyResponse>("/auth/pin/verify", {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export type DiscountMode = "FLAT" | "PERCENTAGE";

export type FinancialActionResult = {
  status: string;
  actionType: OverrideActionType;
  approverUserId: string;
};

export type DiscountResult = FinancialActionResult & {
  orderId: string;
  discountAmount: string;
  subtotal: string;
  newTotal: string;
};

export type VoidResult = FinancialActionResult & {
  orderId: string;
  voidedAmount: string;
  paymentsVoided: number;
  voidedAt: string;
};

export type RefundResult = FinancialActionResult & {
  refundId: string;
  paymentId: string;
  orderId: string;
  amount: string;
  totalRefunded: string;
  remainingRefundable: string;
  paymentStatus: string;
  providerStatus: string;
};

export async function applyOrderDiscount(
  session: StaffSession,
  payload: { overrideToken: string; orderId: string; mode: DiscountMode; value: number; reason?: string },
): Promise<DiscountResult> {
  return apiRequest<DiscountResult>("/financial/discount", { method: "POST", token: session.accessToken, body: payload });
}

export async function voidOrder(
  session: StaffSession,
  payload: { overrideToken: string; orderId: string; reason?: string },
): Promise<VoidResult> {
  return apiRequest<VoidResult>("/financial/void", { method: "POST", token: session.accessToken, body: payload });
}

export async function refundPayment(
  session: StaffSession,
  payload: { overrideToken: string; paymentId: string; amount?: number; reason?: string },
): Promise<RefundResult> {
  return apiRequest<RefundResult>("/financial/refund", { method: "POST", token: session.accessToken, body: payload });
}

export type ReconciliationReport = {
  businessDate: string;
  branchId?: string | null;
  grossSales: string;
  totalRefunds: string;
  totalVoids: string;
  totalDiscounts: string;
  netSales: string;
  expectedCash: string;
  paidOrders: number;
  voidedOrders: number;
  refundCount: number;
  byMethod: { method: string; amount: string; count: number }[];
  shifts: { closedShifts: number; countedCash: string; expectedCash: string; variance: string };
  signOff?: {
    id: string;
    signedBy: string;
    signedAt: string;
    countedCash?: string | null;
    cashVariance?: string | null;
    notes?: string | null;
  } | null;
};

export async function getReconciliation(session: StaffSession, businessDate: string, branchId?: string): Promise<ReconciliationReport> {
  const suffix = branchId ? `?branchId=${encodeURIComponent(branchId)}` : "";
  return apiRequest<ReconciliationReport>(`/financial/reconciliation/${businessDate}${suffix}`, { token: session.accessToken });
}

export async function signOffReconciliation(
  session: StaffSession,
  businessDate: string,
  payload: { overrideToken: string; branchId?: string; countedCash?: number; notes?: string },
): Promise<ReconciliationReport> {
  return apiRequest<ReconciliationReport>(`/financial/reconciliation/${businessDate}/sign-off`, {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export type FinancialAuditRecord = {
  id: string;
  action: "DISCOUNT_APPLIED" | "ORDER_VOIDED" | "PAYMENT_REFUNDED" | "RECONCILIATION_SIGNED_OFF";
  actorId?: string | null;
  actorName?: string | null;
  entityType?: string | null;
  entityId?: string | null;
  metadata?: string | null;
  createdAt: string;
};

export async function getFinancialAudit(session: StaffSession, action?: string): Promise<FinancialAuditRecord[]> {
  const suffix = action ? `?action=${encodeURIComponent(action)}` : "";
  return apiRequest<FinancialAuditRecord[]>(`/financial/audit${suffix}`, { token: session.accessToken });
}

export type OfferType = "BUY_X_GET_Y" | "BUY_X_GET_OTHER" | "PERCENT_OFF" | "COMBO";

export type MenuOfferRecord = {
  id: string;
  name: string;
  description?: string | null;
  offerType: OfferType;
  menuItemId?: string | null;
  menuItemName?: string | null;
  buyQuantity: number;
  freeQuantity: number;
  freeMenuItemId?: string | null;
  freeMenuItemName?: string | null;
  percentOff?: string | null;
  comboPrice?: string | null;
  comboItems: { menuItemId: string; menuItemName: string; quantity: number }[];
  /** MON..SUN; empty = every day. */
  daysOfWeek: string[];
  /** "HH:mm[:ss]"; both null = all day. */
  dailyStartTime?: string | null;
  dailyEndTime?: string | null;
  branchId?: string | null;
  branchName?: string | null;
  startsAt?: string | null;
  endsAt?: string | null;
  active: boolean;
  running: boolean;
  /** e.g. "Buy 2 Kelewele, get 1 free". */
  summary: string;
  /** e.g. "Mon, Fri · 16:00–18:00"; null = all day, every day. */
  schedule?: string | null;
  createdAt: string;
};

export type MenuOfferUpsertRequest = {
  name: string;
  description?: string;
  offerType: OfferType;
  menuItemId?: string;
  buyQuantity?: number;
  freeQuantity?: number;
  freeMenuItemId?: string;
  percentOff?: number;
  comboPrice?: number;
  comboItems?: { menuItemId: string; quantity: number }[];
  startsAt?: string;
  endsAt?: string;
  daysOfWeek?: string[];
  dailyStartTime?: string;
  dailyEndTime?: string;
  branchId?: string;
  active?: boolean;
};

/** An offer as customers see it (GET /promotions/offers/public). */
export type PublicOfferRecord = {
  id: string;
  name: string;
  description?: string | null;
  offerType: OfferType;
  summary: string;
  schedule?: string | null;
  /** False outside its days or hours (e.g. a happy hour later today). */
  runningNow: boolean;
  menuItemIds: string[];
  branchId?: string | null;
  branchName?: string | null;
  startsAt?: string | null;
  endsAt?: string | null;
};

export async function getPublicOffers(branchId?: string): Promise<PublicOfferRecord[]> {
  const query = branchId ? `?branchId=${encodeURIComponent(branchId)}` : "";
  return apiRequest<PublicOfferRecord[]>(`/promotions/offers/public${query}`);
}

export async function getMenuOffers(session: StaffSession): Promise<MenuOfferRecord[]> {
  return apiRequest<MenuOfferRecord[]>("/promotions/offers", { token: session.accessToken });
}

export async function createMenuOffer(session: StaffSession, payload: MenuOfferUpsertRequest): Promise<MenuOfferRecord> {
  return apiRequest<MenuOfferRecord>("/promotions/offers", { method: "POST", token: session.accessToken, body: payload });
}

export async function updateMenuOffer(session: StaffSession, id: string, payload: MenuOfferUpsertRequest): Promise<MenuOfferRecord> {
  return apiRequest<MenuOfferRecord>(`/promotions/offers/${id}`, { method: "PUT", token: session.accessToken, body: payload });
}

export async function setMenuOfferActive(session: StaffSession, id: string, active: boolean): Promise<MenuOfferRecord> {
  return apiRequest<MenuOfferRecord>(`/promotions/offers/${id}/status`, {
    method: "PATCH",
    token: session.accessToken,
    body: { active },
  });
}

export async function deleteMenuOffer(session: StaffSession, id: string): Promise<void> {
  await apiRequest<void>(`/promotions/offers/${id}`, { method: "DELETE", token: session.accessToken });
}

export type PromoValidationRecord = { code: string; discountType: PromoDiscountType; discountValue: string; valid: boolean; itemScoped?: boolean };

export async function validatePromoCode(session: StaffSession, code: string, subtotal: number): Promise<PromoValidationRecord> {
  return apiRequest<PromoValidationRecord>(
    `/promotions/codes/validate/${encodeURIComponent(code.trim().toUpperCase())}?subtotal=${subtotal.toFixed(2)}`,
    { token: session.accessToken },
  );
}

export async function createReservation(
  session: StaffSession,
  payload: {
    tableId: string;
    customerName?: string;
    customerPhone?: string;
    partySize: number;
    reservedAt: string;
    durationMins?: number;
    notes?: string;
  },
): Promise<ReservationRecord> {
  return apiRequest<ReservationRecord>("/reservations", {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function getReservations(
  session: StaffSession,
  params?: { date?: string; tableId?: string },
): Promise<ReservationRecord[]> {
  const query = new URLSearchParams();
  if (params?.date) query.set("date", params.date);
  if (params?.tableId) query.set("tableId", params.tableId);
  const suffix = query.toString() ? `?${query.toString()}` : "";
  return apiRequest<ReservationRecord[]>(`/reservations${suffix}`, { token: session.accessToken });
}

export async function updateReservationStatus(
  session: StaffSession,
  reservationId: string,
  status: ReservationStatus,
  options?: { waiveFees?: boolean },
): Promise<ReservationRecord> {
  return apiRequest<ReservationRecord>(`/reservations/${reservationId}/status`, {
    method: "PATCH",
    token: session.accessToken,
    body: { status, waiveFees: options?.waiveFees ?? null },
  });
}

// ------------------------------------------------------------------------------------------ reservation deposits

/** Public: the deposit a party of this size would pay at this table. */
export async function getDepositPolicy(tableId: string | null, partySize: number): Promise<DepositPolicy> {
  const query = new URLSearchParams({ partySize: String(partySize) });
  if (tableId) query.set("tableId", tableId);
  return apiRequest<DepositPolicy>(`/reservations/deposit-policy?${query.toString()}`);
}

/** Public: pay the deposit online with the reservation code. */
export async function payDepositByCode(
  code: string,
  method: "MOBILE_MONEY" | "CARD",
  momoPhone?: string,
): Promise<PaymentInitiateRecord> {
  return apiRequest<PaymentInitiateRecord>("/reservations/lookup/deposit/pay", {
    method: "POST",
    body: { code, method, momoPhone: momoPhone || null },
  });
}

/** Public: "I've paid" — asks the provider and returns the updated booking. */
export async function verifyDepositByCode(code: string, paymentId: string): Promise<PublicReservationView> {
  return apiRequest<PublicReservationView>("/reservations/lookup/deposit/verify", {
    method: "POST",
    body: { code, paymentId },
  });
}

/** Staff take a deposit (cash at the counter, or start an online charge). */
export async function takeReservationDeposit(
  session: StaffSession,
  reservationId: string,
  method: "MOBILE_MONEY" | "CARD" | "CASH",
  momoPhone?: string,
): Promise<PaymentInitiateRecord> {
  return apiRequest<PaymentInitiateRecord>(`/reservations/${reservationId}/deposit/pay`, {
    method: "POST",
    token: session.accessToken,
    body: { method, momoPhone: momoPhone || null },
  });
}

export async function getReservationDeposit(
  session: StaffSession,
  reservationId: string,
): Promise<{ deposit: DepositView; ledger: DepositLedgerLine[] }> {
  return apiRequest(`/reservations/${reservationId}/deposit`, { token: session.accessToken });
}

export async function refundReservationDeposit(
  session: StaffSession,
  reservationId: string,
): Promise<{ deposit: DepositView; ledger: DepositLedgerLine[] }> {
  return apiRequest(`/reservations/${reservationId}/deposit/refund`, { method: "POST", token: session.accessToken });
}

/** Take a reservation's deposit off an order's bill. {@code reservation} is "R-XXXXXX" or the guest's code. */
export async function applyReservationDeposit(
  session: StaffSession,
  orderId: string,
  reservation: string,
): Promise<DepositApplyResult> {
  return apiRequest<DepositApplyResult>(`/orders/${orderId}/reservation-deposit`, {
    method: "POST",
    token: session.accessToken,
    body: { reservation },
  });
}

export async function getReservationPaymentSettings(
  session: StaffSession,
  branchId?: string | null,
): Promise<ReservationPaymentSettingsRecord> {
  const suffix = branchId ? `?branchId=${encodeURIComponent(branchId)}` : "";
  return apiRequest<ReservationPaymentSettingsRecord>(`/reservations/payment-settings${suffix}`, {
    token: session.accessToken,
  });
}

export async function saveReservationPaymentSettings(
  session: StaffSession,
  settings: ReservationPaymentSettings,
  branchId?: string | null,
): Promise<ReservationPaymentSettingsRecord> {
  const suffix = branchId ? `?branchId=${encodeURIComponent(branchId)}` : "";
  return apiRequest<ReservationPaymentSettingsRecord>(`/reservations/payment-settings${suffix}`, {
    method: "PUT",
    token: session.accessToken,
    body: settings,
  });
}

export async function getDepositReport(session: StaffSession, from: string, to: string): Promise<DepositReport> {
  const query = new URLSearchParams({ from, to });
  return apiRequest<DepositReport>(`/reservations/deposits/report?${query.toString()}`, { token: session.accessToken });
}

export async function cancelReservation(session: StaffSession, reservationId: string): Promise<void> {
  return apiRequest<void>(`/reservations/${reservationId}`, {
    method: "DELETE",
    token: session.accessToken,
  });
}

/** Find an order by the number on the ticket (e.g. 7D63D7F5, with or without #) or its full id. */
export async function lookupOrder(session: StaffSession, number: string): Promise<OrderRecord> {
  return apiRequest<OrderRecord>(`/orders/lookup?number=${encodeURIComponent(number.trim())}`, { token: session.accessToken });
}

export async function initiatePayment(
  session: StaffSession,
  payload: { orderId: string; method: PaymentMethod; momoPhone?: string; idempotencyKey: string; splitId?: string; amountTendered?: number },
): Promise<PaymentInitiateRecord> {
  return apiRequest<PaymentInitiateRecord>("/payments/initiate", {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function getPayment(session: StaffSession, paymentId: string): Promise<PaymentRecord> {
  return apiRequest<PaymentRecord>(`/payments/${paymentId}`, { token: session.accessToken });
}

export async function verifyPayment(session: StaffSession, paymentId: string): Promise<PaymentRecord> {
  return apiRequest<PaymentRecord>(`/payments/${paymentId}/verify`, { token: session.accessToken });
}

export async function retryPayment(
  session: StaffSession,
  paymentId: string,
  payload: { momoPhone: string; idempotencyKey: string },
): Promise<PaymentInitiateRecord> {
  return apiRequest<PaymentInitiateRecord>(`/payments/${paymentId}/retry`, {
    method: "POST",
    token: session.accessToken,
    body: payload,
  });
}

export async function getReceiptByPaymentId(session: StaffSession, paymentId: string): Promise<ReceiptRecord> {
  return apiRequest<ReceiptRecord>(`/payments/${paymentId}/receipt`, { token: session.accessToken });
}

/** One search for a receipt: order number (7D63D7F5), receipt number (RCP-…), payment reference (CASH-…) or a full id. */
export async function findReceipt(session: StaffSession, query: string): Promise<ReceiptRecord> {
  return apiRequest<ReceiptRecord>(`/payments/receipts/search?q=${encodeURIComponent(query.trim())}`, { token: session.accessToken });
}

export async function getReceiptByOrderId(session: StaffSession, orderId: string): Promise<ReceiptRecord> {
  return apiRequest<ReceiptRecord>(`/payments/orders/${orderId}/receipt`, { token: session.accessToken });
}

export async function getAnalyticsRevenue(
  session: StaffSession,
  params?: { from?: string; to?: string; branchId?: string; period?: "DAY" | "WEEK" | "MONTH" },
): Promise<AnalyticsRevenueRecord> {
  const query = new URLSearchParams();
  if (params?.from) query.set("from", params.from);
  if (params?.to) query.set("to", params.to);
  if (params?.branchId) query.set("branchId", params.branchId);
  if (params?.period) query.set("period", params.period);
  const suffix = query.toString() ? `?${query.toString()}` : "";
  return apiRequest<AnalyticsRevenueRecord>(`/analytics/revenue${suffix}`, { token: session.accessToken });
}

export async function getAnalyticsTopItems(
  session: StaffSession,
  params?: { from?: string; to?: string; branchId?: string; limit?: number },
): Promise<AnalyticsTopItemRecord[]> {
  const query = new URLSearchParams();
  if (params?.from) query.set("from", params.from);
  if (params?.to) query.set("to", params.to);
  if (params?.branchId) query.set("branchId", params.branchId);
  if (params?.limit) query.set("limit", String(params.limit));
  const suffix = query.toString() ? `?${query.toString()}` : "";
  return normalizeTopItems(await apiRequest<AnalyticsTopItemRecord[]>(`/analytics/top-items${suffix}`, { token: session.accessToken }));
}

export async function getAnalyticsPeakHours(
  session: StaffSession,
  params?: { from?: string; to?: string; branchId?: string },
): Promise<AnalyticsPeakHourRecord[]> {
  const query = new URLSearchParams();
  if (params?.from) query.set("from", params.from);
  if (params?.to) query.set("to", params.to);
  if (params?.branchId) query.set("branchId", params.branchId);
  const suffix = query.toString() ? `?${query.toString()}` : "";
  return apiRequest<AnalyticsPeakHourRecord[]>(`/analytics/peak-hours${suffix}`, { token: session.accessToken });
}

export async function getAnalyticsAverageOrderValue(
  session: StaffSession,
  params?: { from?: string; to?: string; branchId?: string },
): Promise<AnalyticsAverageOrderValueRecord> {
  const query = new URLSearchParams();
  if (params?.from) query.set("from", params.from);
  if (params?.to) query.set("to", params.to);
  if (params?.branchId) query.set("branchId", params.branchId);
  const suffix = query.toString() ? `?${query.toString()}` : "";
  return apiRequest<AnalyticsAverageOrderValueRecord>(`/analytics/average-order-value${suffix}`, { token: session.accessToken });
}

export async function getAnalyticsOverview(
  session: StaffSession,
  params?: { from?: string; to?: string; branchId?: string; period?: "DAY" | "WEEK" | "MONTH" },
): Promise<AnalyticsOverviewRecord> {
  const query = new URLSearchParams();
  if (params?.from) query.set("from", params.from);
  if (params?.to) query.set("to", params.to);
  if (params?.branchId) query.set("branchId", params.branchId);
  if (params?.period) query.set("period", params.period);
  const suffix = query.toString() ? `?${query.toString()}` : "";
  const overview = await apiRequest<AnalyticsOverviewRecord>(`/analytics/overview${suffix}`, { token: session.accessToken });
  return { ...overview, topItems: normalizeTopItems(overview.topItems) };
}

export type TableSessionRecord = {
  tableId: string;
  tableNumber: string;
  active: boolean;
  sessionCount: number;
  lastSeenAt?: string | null;
};

/** Public: called when a guest opens a table QR link so staff can see who is ordering at the table. */
export async function linkTableSession(tableToken: string, sessionId: string): Promise<TableSessionRecord> {
  return apiRequest<TableSessionRecord>("/qr/sessions/link", { method: "POST", body: { tableToken, sessionId } });
}

export async function getActiveTableSessions(session: StaffSession): Promise<TableSessionRecord[]> {
  return apiRequest<TableSessionRecord[]>("/qr/sessions/active", { token: session.accessToken });
}

export async function getTableSession(session: StaffSession, tableNumber: string): Promise<TableSessionRecord> {
  return apiRequest<TableSessionRecord>(`/qr/sessions/${encodeURIComponent(tableNumber)}/active`, { token: session.accessToken });
}

export async function closeTableSessions(session: StaffSession, tableNumber: string): Promise<void> {
  await apiRequest<void>(`/qr/sessions/${encodeURIComponent(tableNumber)}`, { method: "DELETE", token: session.accessToken });
}

export async function downloadTableQrPdf(session: StaffSession, tableNumber: string): Promise<Blob> {
  const response = await fetch(`${API_PREFIX}/qr/tables/${encodeURIComponent(tableNumber)}/pdf`, {
    headers: { Authorization: `Bearer ${session.accessToken}` },
    cache: "no-store",
  });
  if (!response.ok) {
    throw new Error(`Could not download QR card (status ${response.status})`);
  }
  return response.blob();
}

export type DeliveryZoneRecord = {
  id: string;
  name: string;
  description?: string | null;
  branchId?: string | null;
  fee: string;
  minOrderAmount: string;
  estimatedMinutes: number;
  active: boolean;
};

export type DeliveryZoneUpsertRequest = {
  name: string;
  description?: string;
  branchId?: string;
  fee: number;
  minOrderAmount?: number;
  estimatedMinutes?: number;
  active?: boolean;
};

export type RiderRecord = { id: string; name: string; phone: string; activeDeliveries: number };

export type DeliveryRecord = {
  orderId: string;
  status: OrderRecord["status"];
  deliveryAddress?: string | null;
  total: string;
  deliveryFee: string;
  deliveryZoneId?: string | null;
  estimatedDeliveryTime?: string | null;
  riderId?: string | null;
  riderName?: string | null;
  riderPhone?: string | null;
  riderAssignedAt?: string | null;
  riderLatitude?: number | null;
  riderLongitude?: number | null;
  riderLocationAt?: string | null;
  deliveredAt?: string | null;
  customerPhone?: string | null;
  notes?: string | null;
  createdAt: string;
};

export async function getDeliveryZones(): Promise<DeliveryZoneRecord[]> {
  return apiRequest<DeliveryZoneRecord[]>("/delivery/zones");
}

export async function getAllDeliveryZones(session: StaffSession): Promise<DeliveryZoneRecord[]> {
  return apiRequest<DeliveryZoneRecord[]>("/delivery/zones/all", { token: session.accessToken });
}

export async function createDeliveryZone(session: StaffSession, payload: DeliveryZoneUpsertRequest): Promise<DeliveryZoneRecord> {
  return apiRequest<DeliveryZoneRecord>("/delivery/zones", { method: "POST", token: session.accessToken, body: payload });
}

export async function updateDeliveryZone(session: StaffSession, id: string, payload: DeliveryZoneUpsertRequest): Promise<DeliveryZoneRecord> {
  return apiRequest<DeliveryZoneRecord>(`/delivery/zones/${id}`, { method: "PUT", token: session.accessToken, body: payload });
}

export async function setDeliveryZoneActive(session: StaffSession, id: string, active: boolean): Promise<DeliveryZoneRecord> {
  return apiRequest<DeliveryZoneRecord>(`/delivery/zones/${id}/status`, { method: "PATCH", token: session.accessToken, body: { active } });
}

export async function getRiders(session: StaffSession): Promise<RiderRecord[]> {
  return apiRequest<RiderRecord[]>("/delivery/riders", { token: session.accessToken });
}

export async function assignRider(session: StaffSession, orderId: string, riderId: string): Promise<DeliveryRecord> {
  return apiRequest<DeliveryRecord>(`/delivery/orders/${orderId}/assign`, { method: "POST", token: session.accessToken, body: { riderId } });
}

export async function getRiderQueue(session: StaffSession): Promise<DeliveryRecord[]> {
  return apiRequest<DeliveryRecord[]>("/delivery/rider/orders", { token: session.accessToken });
}

export async function markDeliveryPickedUp(session: StaffSession, orderId: string): Promise<DeliveryRecord> {
  return apiRequest<DeliveryRecord>(`/delivery/orders/${orderId}/pickup`, { method: "POST", token: session.accessToken });
}

export async function markDeliveryDelivered(session: StaffSession, orderId: string): Promise<DeliveryRecord> {
  return apiRequest<DeliveryRecord>(`/delivery/orders/${orderId}/delivered`, { method: "POST", token: session.accessToken });
}

export async function sendRiderLocation(session: StaffSession, orderId: string, latitude: number, longitude: number): Promise<DeliveryRecord> {
  return apiRequest<DeliveryRecord>(`/delivery/orders/${orderId}/location`, {
    method: "POST",
    token: session.accessToken,
    body: { latitude, longitude },
  });
}

export async function getDeliveryTracking(session: StaffSession, orderId: string): Promise<DeliveryRecord> {
  return apiRequest<DeliveryRecord>(`/delivery/orders/${orderId}/tracking`, { token: session.accessToken });
}

// ---------------------------------------------------------------------------
// Downloads and uploads (raw fetch: not JSON)
// ---------------------------------------------------------------------------

export type DownloadedFile = { blob: Blob; filename: string };

export async function rawError(response: Response, fallback: string): Promise<Error> {
  const payload = await parseResponse<{ message?: string } | string | undefined>(response).catch(() => undefined);
  const message = typeof payload === "object" && payload?.message ? payload.message : `${fallback} (status ${response.status})`;
  return new Error(message);
}

export async function downloadFile(session: StaffSession, path: string, fallbackName: string): Promise<DownloadedFile> {
  const response = await fetch(`${API_PREFIX}${path}`, {
    headers: { Authorization: `Bearer ${session.accessToken}` },
    cache: "no-store",
  });
  if (!response.ok) {
    throw await rawError(response, "Download failed");
  }
  const disposition = response.headers.get("content-disposition") ?? "";
  const match = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(disposition);
  return { blob: await response.blob(), filename: match ? decodeURIComponent(match[1]) : fallbackName };
}

/** Saves a downloaded file through a temporary object URL. */
export function saveDownloadedFile(file: DownloadedFile): void {
  const url = URL.createObjectURL(file.blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = file.filename;
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function query(params: Record<string, string | number | undefined>): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== "") search.set(key, String(value));
  }
  const text = search.toString();
  return text ? `?${text}` : "";
}

// ---------------------------------------------------------------------------
// Billing: service charge, taxes, tips
// ---------------------------------------------------------------------------

export type TaxRateRecord = {
  id: string;
  code: string;
  name: string;
  rate: string;
  compound: boolean;
  displayOrder: number;
  active: boolean;
};

export type BillingConfigRecord = {
  serviceChargePercent: string;
  serviceChargeDineInOnly: boolean;
  pricesIncludeTax: boolean;
  taxDeliveryFee: boolean;
  tipsEnabled: boolean;
  taxes: TaxRateRecord[];
};

export type BillingSettingsRequest = {
  serviceChargePercent: number;
  serviceChargeDineInOnly: boolean;
  pricesIncludeTax: boolean;
  taxDeliveryFee: boolean;
  tipsEnabled: boolean;
};

export type TaxRateRequest = {
  code: string;
  name: string;
  rate: number;
  compound: boolean;
  displayOrder?: number;
  active?: boolean;
};

export async function getBillingConfig(): Promise<BillingConfigRecord> {
  return apiRequest<BillingConfigRecord>("/billing/settings");
}

export async function updateBillingSettings(session: StaffSession, payload: BillingSettingsRequest): Promise<BillingConfigRecord> {
  return apiRequest<BillingConfigRecord>("/billing/settings", { method: "PUT", token: session.accessToken, body: payload });
}

export async function createTaxRate(session: StaffSession, payload: TaxRateRequest): Promise<TaxRateRecord> {
  return apiRequest<TaxRateRecord>("/billing/taxes", { method: "POST", token: session.accessToken, body: payload });
}

export async function updateTaxRate(session: StaffSession, id: string, payload: TaxRateRequest): Promise<TaxRateRecord> {
  return apiRequest<TaxRateRecord>(`/billing/taxes/${id}`, { method: "PUT", token: session.accessToken, body: payload });
}

export async function deleteTaxRate(session: StaffSession, id: string): Promise<void> {
  await apiRequest<void>(`/billing/taxes/${id}`, { method: "DELETE", token: session.accessToken });
}

// ---------------------------------------------------------------------------
// Split payments
// ---------------------------------------------------------------------------

export type SplitMode = "BY_ITEMS" | "EQUAL";

export type PaymentSplitRecord = {
  id: string;
  orderId: string;
  participantId?: string | null;
  userId?: string | null;
  displayName: string;
  amount: string;
  status: "PENDING" | "PAID" | "CANCELLED";
  paymentId?: string | null;
  paidAt?: string | null;
};

export async function getOrderSplits(session: StaffSession, orderId: string): Promise<PaymentSplitRecord[]> {
  return apiRequest<PaymentSplitRecord[]>(`/orders/${orderId}/splits`, { token: session.accessToken });
}

export async function createOrderSplits(
  session: StaffSession,
  orderId: string,
  payload: { mode: SplitMode; parts?: number; names?: string[] },
): Promise<PaymentSplitRecord[]> {
  return apiRequest<PaymentSplitRecord[]>(`/orders/${orderId}/splits`, { method: "POST", token: session.accessToken, body: payload });
}

// ---------------------------------------------------------------------------
// Inventory
// ---------------------------------------------------------------------------

export type IngredientRecord = {
  id: string;
  name: string;
  unit: string;
  /** At the branch asked for, or the total across branches when none was. */
  stockQuantity: string;
  lowStockThreshold: string;
  costPerUnit?: string | null;
  low: boolean;
  active: boolean;
  updatedAt: string;
  /** False when this branch has never received or counted it: its orders use none of it. */
  tracked: boolean;
  branchId?: string | null;
  branchName?: string | null;
  /** Across every branch. */
  totalStock: string;
  /** Set when a store item supplies this ingredient: it is received in Store and reaches the kitchen on waybills. */
  suppliedBy?: { storeItemId: string; sku: string; name: string; unit: string; factor: string | number; active: boolean } | null;
};

export type IngredientRequest = {
  name: string;
  unit: string;
  lowStockThreshold?: number;
  costPerUnit?: number;
  initialStock?: number;
  active?: boolean;
};

export type StockMovementReason = "RESTOCK" | "ORDER" | "ORDER_CANCELLED" | "WASTE" | "ADJUSTMENT" | "FROM_STORE";

export type StockMovementRecord = {
  id: string;
  changeQuantity: string;
  balanceAfter: string;
  reason: StockMovementReason;
  orderId?: string | null;
  note?: string | null;
  actorUserId?: string | null;
  createdAt: string;
  branchId?: string | null;
  branchName?: string | null;
  /** Cost per unit at the time (the purchase price for a restock). */
  unitCost?: string | null;
  supplier?: string | null;
  /** The store waybill a FROM_STORE movement came from. */
  referenceNo?: string | null;
};

export type RecipeLineRecord = { ingredientId: string; ingredientName: string; unit: string; quantity: string; costPerUnit?: string | null };

export type FoodCostRecord = {
  from: string;
  to: string;
  branchId?: string | null;
  netSales: string;
  usedCost: string;
  wasteCost: string;
  countDifferenceCost: string;
  purchasesCost: string;
  /** Ingredients used by orders / net sales; null without sales. */
  foodCostPercent?: string | null;
  ingredientsMissingCost: number;
  ingredients: {
    ingredientId: string;
    name: string;
    unit: string;
    usedQuantity: string;
    usedCost: string;
    wasteQuantity: string;
    wasteCost: string;
    countDifference: string;
    countDifferenceCost: string;
    purchasedQuantity: string;
    purchasesCost: string;
    costMissing: boolean;
  }[];
  dishes: { menuItemId: string; name: string; price: string; recipeCost?: string | null; marginPercent?: string | null }[];
};

function branchQuery(branchId?: string | null): string {
  return branchId ? `?branchId=${encodeURIComponent(branchId)}` : "";
}

/** Stock at one branch, or (no branch, admins) the total across branches. Branch staff always get their branch. */
export async function getIngredients(session: StaffSession, branchId?: string | null): Promise<IngredientRecord[]> {
  return apiRequest<IngredientRecord[]>(`/inventory/ingredients${branchQuery(branchId)}`, { token: session.accessToken });
}

export async function getLowStock(session: StaffSession, branchId?: string | null): Promise<IngredientRecord[]> {
  return apiRequest<IngredientRecord[]>(`/inventory/low-stock${branchQuery(branchId)}`, { token: session.accessToken });
}

/** Opening stock (if any) goes to {@code branchId}. */
export async function createIngredient(session: StaffSession, payload: IngredientRequest, branchId?: string | null): Promise<IngredientRecord> {
  return apiRequest<IngredientRecord>(`/inventory/ingredients${branchQuery(branchId)}`, { method: "POST", token: session.accessToken, body: payload });
}

export async function updateIngredient(session: StaffSession, id: string, payload: IngredientRequest): Promise<IngredientRecord> {
  return apiRequest<IngredientRecord>(`/inventory/ingredients/${id}`, { method: "PUT", token: session.accessToken, body: payload });
}

/** A delivery. {@code unitCost} (price paid per unit) becomes the ingredient's cost from now on. */
export async function restockIngredient(
  session: StaffSession,
  id: string,
  quantity: number,
  note?: string,
  extra?: { unitCost?: number; supplier?: string; branchId?: string | null },
): Promise<IngredientRecord> {
  return apiRequest<IngredientRecord>(`/inventory/ingredients/${id}/restock`, {
    method: "POST",
    token: session.accessToken,
    body: { quantity, note, unitCost: extra?.unitCost, supplier: extra?.supplier, branchId: extra?.branchId ?? undefined },
  });
}

export async function adjustIngredient(
  session: StaffSession,
  id: string,
  payload: { reason: "WASTE" | "ADJUSTMENT"; delta?: number; countedQuantity?: number; note?: string; branchId?: string | null },
): Promise<IngredientRecord> {
  return apiRequest<IngredientRecord>(`/inventory/ingredients/${id}/adjust`, { method: "POST", token: session.accessToken, body: payload });
}

export async function getStockMovements(session: StaffSession, id: string, branchId?: string | null): Promise<StockMovementRecord[]> {
  return apiRequest<StockMovementRecord[]>(`/inventory/ingredients/${id}/movements${branchQuery(branchId)}`, { token: session.accessToken });
}

/** Food cost for a period (default the last 30 days), at one branch or all of them. */
export async function getFoodCostReport(
  session: StaffSession,
  params: { from?: string; to?: string; branchId?: string | null },
): Promise<FoodCostRecord> {
  const query = new URLSearchParams();
  if (params.from) query.set("from", params.from);
  if (params.to) query.set("to", params.to);
  if (params.branchId) query.set("branchId", params.branchId);
  return apiRequest<FoodCostRecord>(`/inventory/reports/food-cost${query.toString() ? `?${query}` : ""}`, { token: session.accessToken });
}

/** Ingredients a modifier option (e.g. "Large") uses per unit ordered, on top of the dish's recipe. */
export async function getModifierRecipe(session: StaffSession, optionId: string): Promise<RecipeLineRecord[]> {
  return apiRequest<RecipeLineRecord[]>(`/inventory/modifier-options/${optionId}/recipe`, { token: session.accessToken });
}

export async function setModifierRecipe(
  session: StaffSession,
  optionId: string,
  lines: { ingredientId: string; quantity: number }[],
): Promise<RecipeLineRecord[]> {
  return apiRequest<RecipeLineRecord[]>(`/inventory/modifier-options/${optionId}/recipe`, { method: "PUT", token: session.accessToken, body: lines });
}

export async function getRecipe(session: StaffSession, menuItemId: string): Promise<RecipeLineRecord[]> {
  return apiRequest<RecipeLineRecord[]>(`/inventory/menu-items/${menuItemId}/recipe`, { token: session.accessToken });
}

export async function setRecipe(
  session: StaffSession,
  menuItemId: string,
  lines: { ingredientId: string; quantity: number }[],
): Promise<RecipeLineRecord[]> {
  return apiRequest<RecipeLineRecord[]>(`/inventory/menu-items/${menuItemId}/recipe`, { method: "PUT", token: session.accessToken, body: lines });
}

// ---------------------------------------------------------------------------
// Menu item images
// ---------------------------------------------------------------------------

export async function uploadMenuItemImage(session: StaffSession, menuItemId: string, file: File): Promise<{ menuItemId: string; imageUrl: string }> {
  const form = new FormData();
  form.append("file", file);
  const response = await fetch(`${API_PREFIX}/menu/items/${menuItemId}/image`, {
    method: "POST",
    headers: { Authorization: `Bearer ${session.accessToken}` },
    body: form,
    cache: "no-store",
  });
  if (!response.ok) {
    throw await rawError(response, "Upload failed");
  }
  return parseResponse<{ menuItemId: string; imageUrl: string }>(response);
}

export async function removeMenuItemImage(session: StaffSession, menuItemId: string): Promise<void> {
  await apiRequest<void>(`/menu/items/${menuItemId}/image`, { method: "DELETE", token: session.accessToken });
}

// ---------------------------------------------------------------------------
// Customer feedback
// ---------------------------------------------------------------------------

export type FeedbackRecord = {
  id: string;
  orderId: string;
  customerUserId?: string | null;
  customerName?: string | null;
  rating: number;
  foodRating?: number | null;
  serviceRating?: number | null;
  deliveryRating?: number | null;
  comment?: string | null;
  response?: string | null;
  respondedAt?: string | null;
  createdAt: string;
  branchId?: string | null;
  branchName?: string | null;
  riderUserId?: string | null;
  riderName?: string | null;
  staffUserId?: string | null;
  staffName?: string | null;
  /** A signed-in customer, or a guest who left a phone number: a reply reaches them by WhatsApp. */
  canReceiveReply?: boolean;
};

export type FeedbackScoreRecord = { userId: string; name?: string | null; count: number; average?: string | null; averageOverall?: string | null };

/** Averages per rider (delivery), staff member (service) and dish (food). */
export type FeedbackBreakdownRecord = {
  riders: FeedbackScoreRecord[];
  staff: FeedbackScoreRecord[];
  dishes: { menuItemId: string; name?: string | null; count: number; averageFood?: string | null; averageOverall?: string | null }[];
};

export type FeedbackSummaryRecord = {
  count: number;
  averageRating?: string | null;
  averageFood?: string | null;
  averageService?: string | null;
  averageDelivery?: string | null;
  distribution: Record<string, number>;
  lowRatings: number;
  responded: number;
};

export type FeedbackRequest = {
  rating: number;
  foodRating?: number;
  serviceRating?: number;
  deliveryRating?: number;
  comment?: string;
  guestName?: string;
  /** Guests only: where to send the manager's reply. */
  guestPhone?: string;
};

/** Branch managers get their branch; admins everything, or {@code branchId}. */
export async function getFeedback(
  session: StaffSession,
  params: { from?: string; to?: string; maxRating?: number; branchId?: string } = {},
): Promise<FeedbackRecord[]> {
  return apiRequest<FeedbackRecord[]>(`/feedback${query(params)}`, { token: session.accessToken });
}

export async function getFeedbackSummary(
  session: StaffSession,
  params: { from?: string; to?: string; branchId?: string } = {},
): Promise<FeedbackSummaryRecord> {
  return apiRequest<FeedbackSummaryRecord>(`/feedback/summary${query(params)}`, { token: session.accessToken });
}

export async function getFeedbackBreakdown(
  session: StaffSession,
  params: { from?: string; to?: string; branchId?: string } = {},
): Promise<FeedbackBreakdownRecord> {
  return apiRequest<FeedbackBreakdownRecord>(`/feedback/breakdown${query(params)}`, { token: session.accessToken });
}

/** A signed-in customer rates their own completed or delivered order. */
export async function submitOrderFeedback(session: StaffSession, orderId: string, payload: FeedbackRequest): Promise<FeedbackRecord> {
  return apiRequest<FeedbackRecord>(`/orders/${orderId}/feedback`, { method: "POST", token: session.accessToken, body: payload });
}

export async function respondToFeedback(session: StaffSession, id: string, response: string): Promise<FeedbackRecord> {
  return apiRequest<FeedbackRecord>(`/feedback/${id}/respond`, { method: "POST", token: session.accessToken, body: { response } });
}

export async function getOrderFeedback(session: StaffSession, orderId: string): Promise<FeedbackRecord | undefined> {
  return apiRequest<FeedbackRecord | undefined>(`/orders/${orderId}/feedback`, { token: session.accessToken });
}

/** Public: a dine-in guest rates their order from the table QR page. */
/** Whether this phone may still rate an order it placed at the table (null: no longer, so forget it). */
export type GuestRatingPromptRecord = {
  orderId: string;
  orderNumber: string;
  status: PublicOrderTrackingRecord["status"];
  rateable: boolean;
  rated: boolean;
  servedAt?: string | null;
  rateUntil?: string | null;
  /** The restaurant's reply to this guest's rating, once there is one. */
  response?: string | null;
  respondedAt?: string | null;
};

export async function getGuestRatingPrompt(tableToken: string, orderId: string): Promise<GuestRatingPromptRecord | null> {
  const access = loadTableAccess(tableToken);
  const response = await fetch(
    `${API_PREFIX}/orders/public/dine-in/tables/${encodeURIComponent(tableToken)}/orders/${encodeURIComponent(orderId)}/rating`,
    { cache: "no-store", headers: access ? { [TABLE_ACCESS_HEADER]: access } : undefined },
  );
  // 403: this device no longer has access to the table (session over or token expired): nothing to rate here.
  if (response.status === 403 || response.status === 404 || response.status === 410) return null;
  if (!response.ok) throw new Error(`Request failed with status ${response.status}`);
  return (await response.json()) as GuestRatingPromptRecord;
}

export async function submitGuestFeedback(tableToken: string, orderId: string, payload: FeedbackRequest): Promise<FeedbackRecord> {
  return apiRequest<FeedbackRecord>(
    `/orders/public/dine-in/tables/${encodeURIComponent(tableToken)}/orders/${orderId}/feedback`,
    { method: "POST", body: payload },
  );
}

// ---------------------------------------------------------------------------
// Report exports (CSV / PDF)
// ---------------------------------------------------------------------------

export type ReportFormat = "CSV" | "PDF";
export type ReportKind = "sales" | "reconciliation" | "audit" | "timesheet" | "walkouts";

export async function downloadReport(
  session: StaffSession,
  kind: ReportKind,
  params: { from?: string; to?: string; date?: string; branchId?: string; format: ReportFormat },
): Promise<DownloadedFile> {
  const ext = params.format === "PDF" ? "pdf" : "csv";
  return downloadFile(session, `/reports/${kind}${query(params)}`, `${kind}-report.${ext}`);
}

// ---------------------------------------------------------------------------
// Workforce: scheduling and timesheets
// ---------------------------------------------------------------------------

export type ScheduleRecord = {
  id: string;
  userId: string;
  userName: string;
  branchId?: string | null;
  startsAt: string;
  endsAt: string;
  minutes: number;
  position?: string | null;
  notes?: string | null;
};

export type ScheduleRequest = {
  userId: string;
  branchId?: string;
  startsAt: string;
  endsAt: string;
  position?: string;
  notes?: string;
};

export type TimeEntryRecord = {
  id: string;
  userId: string;
  scheduleId?: string | null;
  clockInAt: string;
  clockOutAt?: string | null;
  breakMinutes: number;
  workedMinutes: number;
  lateMinutes: number;
  notes?: string | null;
  editReason?: string | null;
  open: boolean;
};

export type TimesheetRowRecord = {
  userId: string;
  name: string;
  role: string;
  workedMinutes: number;
  scheduledMinutes: number;
  overtimeMinutes: number;
  lateArrivals: number;
  missedShifts: number;
  entryCount: number;
  entries: TimeEntryRecord[];
};

export async function getSchedules(session: StaffSession, from: string, to: string, userId?: string): Promise<ScheduleRecord[]> {
  return apiRequest<ScheduleRecord[]>(`/scheduling/shifts${query({ from, to, userId })}`, { token: session.accessToken });
}

export async function getMySchedules(session: StaffSession, from: string, to: string): Promise<ScheduleRecord[]> {
  return apiRequest<ScheduleRecord[]>(`/scheduling/my-shifts${query({ from, to })}`, { token: session.accessToken });
}

export async function createSchedule(session: StaffSession, payload: ScheduleRequest): Promise<ScheduleRecord> {
  return apiRequest<ScheduleRecord>("/scheduling/shifts", { method: "POST", token: session.accessToken, body: payload });
}

export async function updateSchedule(session: StaffSession, id: string, payload: ScheduleRequest): Promise<ScheduleRecord> {
  return apiRequest<ScheduleRecord>(`/scheduling/shifts/${id}`, { method: "PUT", token: session.accessToken, body: payload });
}

export async function deleteSchedule(session: StaffSession, id: string): Promise<void> {
  await apiRequest<void>(`/scheduling/shifts/${id}`, { method: "DELETE", token: session.accessToken });
}

export async function getClockStatus(session: StaffSession): Promise<TimeEntryRecord | undefined> {
  return apiRequest<TimeEntryRecord | undefined>("/timeclock/status", { token: session.accessToken });
}

export async function clockIn(session: StaffSession, notes?: string): Promise<TimeEntryRecord> {
  return apiRequest<TimeEntryRecord>("/timeclock/clock-in", { method: "POST", token: session.accessToken, body: { notes } });
}

export async function clockOut(session: StaffSession, breakMinutes?: number): Promise<TimeEntryRecord> {
  return apiRequest<TimeEntryRecord>("/timeclock/clock-out", { method: "POST", token: session.accessToken, body: { breakMinutes } });
}

export async function editTimeEntry(
  session: StaffSession,
  id: string,
  payload: { clockInAt?: string; clockOutAt?: string; breakMinutes?: number; reason: string },
): Promise<TimeEntryRecord> {
  return apiRequest<TimeEntryRecord>(`/timeclock/entries/${id}`, { method: "PUT", token: session.accessToken, body: payload });
}

export async function getTimesheet(session: StaffSession, from: string, to: string, userId?: string): Promise<TimesheetRowRecord[]> {
  return apiRequest<TimesheetRowRecord[]>(`/timeclock/timesheet${query({ from, to, userId })}`, { token: session.accessToken });
}

export async function getMyTimesheet(session: StaffSession, from: string, to: string): Promise<TimesheetRowRecord[]> {
  return apiRequest<TimesheetRowRecord[]>(`/timeclock/my-timesheet${query({ from, to })}`, { token: session.accessToken });
}

// ---------------------------------------------------------------------------
// Account recovery
// ---------------------------------------------------------------------------

export async function requestPasswordReset(emailOrPhone: string): Promise<{ message: string }> {
  return apiRequest<{ message: string }>("/auth/password/forgot", { method: "POST", body: { emailOrPhone } });
}

export async function resetPassword(token: string, newPassword: string): Promise<void> {
  await apiRequest<void>("/auth/password/reset", { method: "POST", body: { token, newPassword } });
}

export async function changePassword(session: StaffSession, currentPassword: string, newPassword: string): Promise<void> {
  await apiRequest<void>("/auth/password/change", { method: "POST", token: session.accessToken, body: { currentPassword, newPassword } });
}

export async function requestEmailVerification(session: StaffSession): Promise<void> {
  await apiRequest<void>("/auth/email/verification", { method: "POST", token: session.accessToken });
}

export async function verifyEmail(token: string): Promise<void> {
  await apiRequest<void>("/auth/email/verify", { method: "POST", body: { token } });
}

export async function adminResetUserPassword(session: StaffSession, userId: string): Promise<void> {
  await apiRequest<void>(`/users/${userId}/password-reset`, { method: "POST", token: session.accessToken });
}

export type StaffMemberRecord = { id: string; name: string; role: StaffRole; branchId?: string | null };

/** Staff who can be put on the rota (managers and admins). */
export async function getSchedulableStaff(session: StaffSession): Promise<StaffMemberRecord[]> {
  return apiRequest<StaffMemberRecord[]>("/scheduling/staff", { token: session.accessToken });
}

// ---------------------------------------------------------------------------
// Guest split payments (public, scoped to the table QR token)
// ---------------------------------------------------------------------------

function guestOrderPath(tableToken: string, orderId: string): string {
  return `/orders/public/dine-in/tables/${encodeURIComponent(tableToken)}/orders/${orderId}`;
}

export async function getGuestSplits(tableToken: string, orderId: string): Promise<PaymentSplitRecord[]> {
  return apiRequest<PaymentSplitRecord[]>(`${guestOrderPath(tableToken, orderId)}/splits`);
}

export async function createGuestSplits(tableToken: string, orderId: string, parts: number, names?: string[]): Promise<PaymentSplitRecord[]> {
  return apiRequest<PaymentSplitRecord[]>(`${guestOrderPath(tableToken, orderId)}/splits`, {
    method: "POST",
    body: { parts, names: names && names.length > 0 ? names : undefined },
  });
}

export async function payGuestSplit(
  tableToken: string,
  orderId: string,
  splitId: string,
  momoPhone: string,
  idempotencyKey: string,
): Promise<PaymentInitiateRecord> {
  return apiRequest<PaymentInitiateRecord>(`${guestOrderPath(tableToken, orderId)}/splits/${splitId}/pay`, {
    method: "POST",
    body: { momoPhone, idempotencyKey },
  });
}

/** Pay a whole (unsplit) table order by Mobile Money as a guest. */
export async function payGuestOrder(
  tableToken: string,
  orderId: string,
  momoPhone: string,
  idempotencyKey: string,
): Promise<PaymentInitiateRecord> {
  return apiRequest<PaymentInitiateRecord>(`${guestOrderPath(tableToken, orderId)}/pay`, {
    method: "POST",
    body: { momoPhone, idempotencyKey },
  });
}

export async function verifyGuestPayment(tableToken: string, orderId: string, paymentId: string): Promise<PaymentRecord> {
  return apiRequest<PaymentRecord>(`${guestOrderPath(tableToken, orderId)}/payments/${paymentId}/verify`, { method: "POST" });
}

/* ------------------------------------------------------------------ */
/* Public customer endpoints and order quote (UI redesign)             */
/* ------------------------------------------------------------------ */

export async function getPublicMenuItem(menuItemId: string): Promise<MenuItemRecord> {
  return apiRequest<MenuItemRecord>(`/menu/items/${menuItemId}`);
}

export async function createGuestReservation(payload: {
  tableId: string;
  customerName: string;
  customerPhone: string;
  partySize: number;
  reservedAt: string;
  durationMins?: number;
  notes?: string;
}): Promise<ReservationRecord> {
  return apiRequest<ReservationRecord>("/reservations", { method: "POST", body: payload });
}

export type TrackStage = "ORDER_CONFIRMED" | "PAYMENT_CONFIRMED" | "PREPARING" | "READY_FOR_PICKUP" | "OUT_FOR_DELIVERY" | "COMPLETED" | "CANCELLED";

/** Public order tracking (by tracking code). `details` is only present after SMS verification. */
export type PublicOrderTrackView = {
  trackingCode: string;
  type: "PICKUP" | "DELIVERY" | "DINE_IN";
  status: OrderRecord["status"];
  progress: { stage: TrackStage; label: string; steps: { stage: TrackStage; label: string; state: "DONE" | "CURRENT" | "UPCOMING" }[] };
  paymentStatus: "PAID" | "PARTIALLY_PAID" | "UNPAID";
  branchName?: string | null;
  placedAt: string;
  updatedAt: string;
  estimatedReadyAt?: string | null;
  cancelReason?: string | null;
  items: { name: string; quantity: number; options: string[] }[];
  subtotal: string;
  discountTotal: string;
  deliveryFee: string;
  total: string;
  verificationPhoneMasked?: string | null;
  verified: boolean;
  details?: {
    customerName?: string | null;
    customerPhone?: string | null;
    deliveryAddress?: string | null;
    pickupCode?: string | null;
    riderLatitude?: number | null;
    riderLongitude?: number | null;
    riderLocationAt?: string | null;
  } | null;
};

export async function trackOrderPublic(code: string, accessToken?: string): Promise<PublicOrderTrackView> {
  return apiRequest<PublicOrderTrackView>("/orders/public/track", { method: "POST", body: { code, accessToken } });
}

export async function requestTrackVerification(code: string): Promise<{ phoneMasked: string; expiresInSeconds: number; resendAfterSeconds: number }> {
  return apiRequest("/orders/public/track/verify/request", { method: "POST", body: { code } });
}

export async function verifyTrack(code: string, otp: string): Promise<{ accessToken: string; expiresInSeconds: number }> {
  return apiRequest("/orders/public/track/verify", { method: "POST", body: { code, otp } });
}

/** Find a booking by its reservation code (sent in the body so it stays out of URLs and logs). */
export async function lookupReservationByCode(code: string): Promise<PublicReservationView> {
  return apiRequest<PublicReservationView>("/reservations/lookup", { method: "POST", body: { code } });
}

export async function cancelReservationByCode(code: string, reason?: string): Promise<PublicReservationView> {
  return apiRequest<PublicReservationView>("/reservations/lookup/cancel", { method: "POST", body: { code, reason } });
}

/** Staff: text the guest a fresh code (the old one stops working). */
export async function reissueReservationCode(session: StaffSession, reservationId: string): Promise<ReservationRecord> {
  return apiRequest<ReservationRecord>(`/reservations/${reservationId}/code/reissue`, { method: "POST", token: session.accessToken });
}

export type OrderQuoteRecord = {
  subtotal: string;
  offerDiscount: string;
  promoCode?: string | null;
  promoDiscount: string;
  loyaltyPointsRedeemed: number;
  loyaltyDiscount: string;
  deliveryFee: string;
  /** Delivery fee removed by a free-delivery code (deliveryFee is after it). */
  deliveryFeeWaived?: string;
  serviceCharge?: string | null;
  taxTotal?: string | null;
  taxInclusive?: boolean;
  taxLines?: { code: string; name: string; rate: string; amount: string }[];
  tipAmount?: string | null;
  discountTotal: string;
  total: string;
  appliedOffers?: { offerId: string; name: string; discount: string }[];
  /** Nudges to complete a deal, e.g. "Add 1 more Kelewele: it's free". */
  offerHints?: { offerId: string; offerName: string; menuItemId: string; quantity: number; message: string }[];
};

export async function quoteOrder(
  session: StaffSession,
  payload: Parameters<typeof createOrder>[1],
): Promise<OrderQuoteRecord> {
  // Same channel header as order creation, so channel-limited promo codes are quoted exactly as they will be charged.
  return apiRequest<OrderQuoteRecord>("/orders/quote", {
    method: "POST",
    token: session.accessToken,
    body: payload,
    headers: session.user.role === "CUSTOMER" ? { "X-Client-Channel": "WEB" } : undefined,
  });
}


/* ================================================================== */
/* Restaurant profile                                                  */
/* ================================================================== */

export type RestaurantProfileRecord = {
  name: string;
  tagline?: string | null;
  about?: string | null;
  address?: string | null;
  phone?: string | null;
  email?: string | null;
  websiteUrl?: string | null;
  heroImageUrl?: string | null;
  currency: string;
  openingHours: string[];
  latitude?: number | null;
  longitude?: number | null;
  receiptFooter?: string | null;
  updatedAt?: string;
};

export async function getRestaurantProfile(): Promise<RestaurantProfileRecord> {
  return apiRequest<RestaurantProfileRecord>("/restaurant/profile");
}

export async function updateRestaurantProfile(session: StaffSession, payload: Omit<RestaurantProfileRecord, "updatedAt">): Promise<RestaurantProfileRecord> {
  return apiRequest<RestaurantProfileRecord>("/restaurant/profile", { method: "PUT", token: session.accessToken, body: payload });
}

/* ================================================================== */
/* Kitchen: item-level ready                                           */
/* ================================================================== */

export async function setOrderItemReady(session: StaffSession, orderId: string, itemId: string, ready: boolean): Promise<OrderRecord> {
  return apiRequest<OrderRecord>(`/orders/${orderId}/items/${itemId}/ready`, { method: "PATCH", token: session.accessToken, body: { ready } });
}

/* ================================================================== */
/* Service requests (call a waiter / bill)                             */
/* ================================================================== */

export type ServiceRequestType = "CALL_WAITER" | "BILL" | "OTHER";
export type ServiceRequestStatus = "OPEN" | "ACKNOWLEDGED" | "RESOLVED";
export type ServiceRequestRecord = {
  id: string;
  tableId: string;
  tableNumber: string;
  branchId?: string | null;
  type: ServiceRequestType;
  note?: string | null;
  status: ServiceRequestStatus;
  createdAt: string;
  acknowledgedAt?: string | null;
  resolvedAt?: string | null;
};

export async function createTableServiceRequest(tableToken: string, type: ServiceRequestType, note?: string): Promise<ServiceRequestRecord> {
  return apiRequest<ServiceRequestRecord>(`/tables/public/${encodeURIComponent(tableToken)}/requests`, { method: "POST", body: { type, note } });
}

export async function getTableServiceRequests(tableToken: string): Promise<ServiceRequestRecord[]> {
  return apiRequest<ServiceRequestRecord[]>(`/tables/public/${encodeURIComponent(tableToken)}/requests`);
}

export async function getServiceRequests(session: StaffSession, includeResolved = false): Promise<ServiceRequestRecord[]> {
  return apiRequest<ServiceRequestRecord[]>(`/service-requests${includeResolved ? "?includeResolved=true" : ""}`, { token: session.accessToken });
}

export async function updateServiceRequest(session: StaffSession, id: string, status: Exclude<ServiceRequestStatus, "OPEN">): Promise<ServiceRequestRecord> {
  return apiRequest<ServiceRequestRecord>(`/service-requests/${id}`, { method: "PATCH", token: session.accessToken, body: { status } });
}

/* ================================================================== */
/* Printing                                                            */
/* ================================================================== */

export type PrinterKind = "RECEIPT" | "KITCHEN";
export type PrinterRecord = {
  id: string;
  branchId?: string | null;
  name: string;
  kind: PrinterKind;
  host: string;
  port: number;
  paperWidthMm: 58 | 80;
  active: boolean;
};
export type PrinterUpsert = Omit<PrinterRecord, "id">;
export type PrintResultRecord = { printerId: string; printerName: string; sent: boolean; bytes: number; message: string };

export async function getPrinters(session: StaffSession): Promise<PrinterRecord[]> {
  return apiRequest<PrinterRecord[]>("/printers", { token: session.accessToken });
}

export async function savePrinter(session: StaffSession, payload: PrinterUpsert, id?: string): Promise<PrinterRecord> {
  return apiRequest<PrinterRecord>(id ? `/printers/${id}` : "/printers", { method: id ? "PUT" : "POST", token: session.accessToken, body: payload });
}

export async function deletePrinter(session: StaffSession, id: string): Promise<void> {
  return apiRequest<void>(`/printers/${id}`, { method: "DELETE", token: session.accessToken });
}

export async function testPrinter(session: StaffSession, id: string): Promise<PrintResultRecord> {
  return apiRequest<PrintResultRecord>(`/printers/${id}/test`, { method: "POST", token: session.accessToken });
}

export async function sendOrderToPrinter(session: StaffSession, orderId: string, kind: "receipt" | "kitchen", printerId?: string): Promise<PrintResultRecord> {
  return apiRequest<PrintResultRecord>(`/orders/${orderId}/print/${kind}`, { method: "POST", token: session.accessToken, body: printerId ? { printerId } : {} });
}

/* ================================================================== */
/* Customer accounts (web)                                             */
/* ================================================================== */

export async function requestOtp(phone: string, purpose: "REGISTER" | "LOGIN" | "CHECKOUT"): Promise<{ expiresInSeconds: number; resendAfterSeconds: number }> {
  return apiRequest("/auth/otp/request", { method: "POST", body: { phone, purpose } });
}

export async function verifyOtp(phone: string, code: string): Promise<{ phone: string; verificationToken: string }> {
  return apiRequest("/auth/otp/verify", { method: "POST", body: { phone, code } });
}

export async function loginWithOtp(phone: string, code: string): Promise<StaffSession> {
  const response = await apiRequest<AuthResponse>("/auth/otp/login", { method: "POST", body: { phone, code } });
  return {
    accessToken: response.accessToken,
    refreshToken: response.refreshToken,
    expiresAtEpochMs: Date.now() + response.expiresIn * 1000,
    user: response.user,
  };
}

/** Guest checkout: proves the phone by SMS code and signs in (a passwordless customer account is created if new). */
export async function checkoutWithOtp(phone: string, code: string, name?: string): Promise<StaffSession> {
  const response = await apiRequest<AuthResponse>("/auth/otp/checkout", { method: "POST", body: { phone, code, name } });
  return {
    accessToken: response.accessToken,
    refreshToken: response.refreshToken,
    expiresAtEpochMs: Date.now() + response.expiresIn * 1000,
    user: response.user,
  };
}

export async function registerCustomer(payload: { name: string; phone: string; email?: string; password: string; verificationToken: string }): Promise<StaffSession> {
  await apiRequest<RegisterResponse>("/auth/register", { method: "POST", body: payload });
  return loginStaff(payload.phone, payload.password);
}

export type CustomerProfileRecord = { id: string; name: string; phone: string; email?: string | null; role: StaffRole; branchId?: string | null; branchName?: string | null };

export async function getMe(session: StaffSession): Promise<CustomerProfileRecord> {
  return apiRequest<CustomerProfileRecord>("/users/me", { token: session.accessToken });
}

export async function updateMe(session: StaffSession, payload: { name: string; email?: string; phone: string }): Promise<CustomerProfileRecord> {
  return apiRequest<CustomerProfileRecord>("/users/me", { method: "PATCH", token: session.accessToken, body: payload });
}

export type CustomerAddressRecord = { id: string; label: string; addressLine: string; city?: string | null; landmark?: string | null; isDefault: boolean };

export async function getMyAddresses(session: StaffSession): Promise<CustomerAddressRecord[]> {
  return apiRequest<CustomerAddressRecord[]>("/users/me/addresses", { token: session.accessToken });
}

export async function addMyAddress(session: StaffSession, payload: Omit<CustomerAddressRecord, "id">): Promise<CustomerAddressRecord> {
  return apiRequest<CustomerAddressRecord>("/users/me/addresses", { method: "POST", token: session.accessToken, body: payload });
}

export async function getMyReservations(session: StaffSession): Promise<ReservationRecord[]> {
  return apiRequest<ReservationRecord[]>("/reservations/mine", { token: session.accessToken });
}

export async function getFavourites(session: StaffSession): Promise<MenuItemRecord[]> {
  return apiRequest<MenuItemRecord[]>("/users/me/favourites", { token: session.accessToken });
}

export async function setFavourite(session: StaffSession, menuItemId: string, favourite: boolean): Promise<void> {
  return apiRequest<void>(`/users/me/favourites/${menuItemId}`, { method: favourite ? "PUT" : "DELETE", token: session.accessToken });
}

/** Guest cart estimate (no sign-in): same pricing rules as the authenticated quote. */
export async function quoteOrderPublic(payload: Parameters<typeof createOrder>[1]): Promise<OrderQuoteRecord> {
  return apiRequest<OrderQuoteRecord>("/orders/public/quote", { method: "POST", body: payload, headers: { "X-Client-Channel": "WEB" } });
}

/* ------------------------------------------------------------------------------------------------------------------
 * Course dining: guests order a meal in courses; waiters, cashiers and managers release each course to the kitchen.
 * ---------------------------------------------------------------------------------------------------------------- */

export type CourseStatus = "PENDING" | "ON_HOLD" | "RELEASED" | "PREPARING" | "READY" | "PARTIALLY_SERVED" | "SERVED" | "CANCELLED";

export type DiningCourseRecord = {
  id: string;
  branchId?: string | null;
  name: string;
  description?: string | null;
  displayOrder: number;
  active: boolean;
  defaultStation?: string | null;
};

export type DiningCoursePayload = {
  name: string;
  description?: string;
  displayOrder?: number;
  active?: boolean;
  defaultStation?: string;
  branchId?: string;
};

/** One dish. No courseId (or a beverage): sent to the kitchen straight away; otherwise held with its course. */
export type DiningSubmitItem = {
  menuItemId: string;
  quantity: number;
  notes?: string;
  modifierOptionIds?: string[];
  courseId?: string;
};

export type DiningItemRecord = {
  itemId: string;
  name: string;
  quantity: number;
  unitPrice: string;
  notes?: string | null;
  modifiers: string[];
  ready: boolean;
};

export type DiningBatchRecord = {
  orderId: string;
  orderNumber: string;
  status: OrderRecord["status"];
  kitchenStation?: string | null;
  createdAt: string;
  releasedAt?: string | null;
  total: string;
  items: DiningItemRecord[];
};

export type DiningOrderCourseRecord = {
  id: string;
  courseId?: string | null;
  courseName: string;
  sequence: number;
  status: CourseStatus;
  releasedAt?: string | null;
  releasedByName?: string | null;
  releasedByRole?: string | null;
  servedAt?: string | null;
  itemCount: number;
  pendingRequestId?: string | null;
  batches: DiningBatchRecord[];
};

export type CourseRequestStatus = "PENDING" | "APPROVED" | "CANCELLED" | "EXPIRED";

export type CourseReleaseRequestRecord = {
  id: string;
  diningOrderId: string;
  diningOrderNumber: string;
  diningOrderCourseId: string;
  courseName?: string | null;
  courseStatus?: CourseStatus | null;
  tableId: string;
  tableNumber?: string | null;
  branchId?: string | null;
  status: CourseRequestStatus;
  requestedAt: string;
  handledBy?: string | null;
  handledByName?: string | null;
  handledByRole?: string | null;
  handledAt?: string | null;
  items: DiningItemRecord[];
};

export type DiningOrderRecord = {
  id: string;
  number: string;
  tableId: string;
  tableNumber: string;
  branchId?: string | null;
  status: "OPEN" | "CLOSED";
  openedAt: string;
  courses: DiningOrderCourseRecord[];
  sentNow: DiningBatchRecord[];
  nextCourseId?: string | null;
  pendingRequest?: CourseReleaseRequestRecord | null;
};

export type ReleaseResultRecord = {
  course: DiningOrderCourseRecord;
  releasedOrders: number;
  message: string;
};

export type PublicDiningCourseRecord = {
  id: string;
  courseId?: string | null;
  courseName: string;
  sequence: number;
  status: CourseStatus;
  releasedAt?: string | null;
  items: { name: string; quantity: number; modifiers: string[]; notes?: string | null }[];
};

export type PublicDiningRecord = {
  tableNumber: string;
  courses: DiningCourseRecord[];
  diningOrderId?: string | null;
  mealCourses: PublicDiningCourseRecord[];
  canRequestNextCourse: boolean;
  nextCourseName?: string | null;
  pendingRequest?: { id: string; courseName?: string | null; status: CourseRequestStatus; requestedAt: string } | null;
};

export type NextCourseRecord = {
  outcome: "REQUESTED" | "ALREADY_PENDING" | "NO_PENDING_COURSE" | "ON_HOLD";
  message: string;
  requestId?: string | null;
  courseName?: string | null;
};

// ---- Guest (table QR)

export async function getPublicDining(tableToken: string): Promise<PublicDiningRecord> {
  return apiRequest<PublicDiningRecord>(`/dining/public/tables/${encodeURIComponent(tableToken)}`);
}

export async function submitPublicDining(
  tableToken: string,
  payload: { items: DiningSubmitItem[]; notes?: string; guestName?: string; guestPhone?: string; sessionRef?: string },
): Promise<PublicDiningRecord> {
  return apiRequest<PublicDiningRecord>(`/dining/public/tables/${encodeURIComponent(tableToken)}/items`, { method: "POST", body: payload });
}

export async function requestNextCourse(tableToken: string, sessionRef?: string): Promise<NextCourseRecord> {
  return apiRequest<NextCourseRecord>(`/dining/public/tables/${encodeURIComponent(tableToken)}/request-next-course`, {
    method: "POST",
    body: { sessionRef },
  });
}

// ---- Staff

export async function getDiningCourses(
  session: StaffSession,
  options: { includeInactive?: boolean; branchId?: string } = {},
): Promise<DiningCourseRecord[]> {
  const params = new URLSearchParams();
  if (options.includeInactive) params.set("includeInactive", "true");
  if (options.branchId) params.set("branchId", options.branchId);
  const query = params.toString() ? `?${params.toString()}` : "";
  return apiRequest<DiningCourseRecord[]>(`/dining/courses${query}`, { token: session.accessToken });
}

export async function createDiningCourse(session: StaffSession, payload: DiningCoursePayload): Promise<DiningCourseRecord> {
  return apiRequest<DiningCourseRecord>("/dining/courses", { method: "POST", token: session.accessToken, body: payload });
}

export async function updateDiningCourse(session: StaffSession, id: string, payload: DiningCoursePayload): Promise<DiningCourseRecord> {
  return apiRequest<DiningCourseRecord>(`/dining/courses/${id}`, { method: "PUT", token: session.accessToken, body: payload });
}

export async function setDiningCourseActive(session: StaffSession, id: string, active: boolean): Promise<DiningCourseRecord> {
  return apiRequest<DiningCourseRecord>(`/dining/courses/${id}/status`, { method: "PATCH", token: session.accessToken, body: { active } });
}

export async function reorderDiningCourses(session: StaffSession, courseIds: string[]): Promise<DiningCourseRecord[]> {
  return apiRequest<DiningCourseRecord[]>("/dining/courses/order", { method: "PUT", token: session.accessToken, body: { courseIds } });
}

export async function getOpenMeals(session: StaffSession): Promise<DiningOrderRecord[]> {
  return apiRequest<DiningOrderRecord[]>("/dining/orders", { token: session.accessToken });
}

export async function submitDiningForTable(
  session: StaffSession,
  tableId: string,
  payload: { items: DiningSubmitItem[]; notes?: string },
): Promise<DiningOrderRecord> {
  return apiRequest<DiningOrderRecord>(`/dining/tables/${tableId}/items`, { method: "POST", token: session.accessToken, body: payload });
}

export type CourseAction = "hold" | "resume" | "serve" | "cancel";

export async function releaseDiningCourse(session: StaffSession, orderCourseId: string): Promise<ReleaseResultRecord> {
  return apiRequest<ReleaseResultRecord>(`/dining/order-courses/${orderCourseId}/release`, { method: "POST", token: session.accessToken });
}

export async function changeDiningCourse(
  session: StaffSession,
  orderCourseId: string,
  action: CourseAction,
  reason?: string,
): Promise<DiningOrderCourseRecord> {
  return apiRequest<DiningOrderCourseRecord>(`/dining/order-courses/${orderCourseId}/${action}`, {
    method: "POST",
    token: session.accessToken,
    body: action === "cancel" ? { reason } : undefined,
  });
}

export async function getCourseRequests(session: StaffSession, pendingOnly = true): Promise<CourseReleaseRequestRecord[]> {
  return apiRequest<CourseReleaseRequestRecord[]>(`/dining/course-release-requests${pendingOnly ? "/pending" : ""}`, {
    token: session.accessToken,
  });
}

export async function releaseCourseRequest(session: StaffSession, requestId: string): Promise<ReleaseResultRecord> {
  return apiRequest<ReleaseResultRecord>(`/dining/course-release-requests/${requestId}/release`, {
    method: "POST",
    token: session.accessToken,
  });
}

export async function dismissCourseRequest(session: StaffSession, requestId: string): Promise<CourseReleaseRequestRecord> {
  return apiRequest<CourseReleaseRequestRecord>(`/dining/course-release-requests/${requestId}/dismiss`, {
    method: "POST",
    token: session.accessToken,
  });
}

// ------------------------------------------------------------------------------------------ saved carts & POS drafts

/** The signed-in customer's cart on the server. version 0 = nothing saved. */
export type SavedCartRecord<T = unknown> = { payload: T; version: number; updatedAt?: string | null };

export async function getMyCart<T>(session: StaffSession): Promise<SavedCartRecord<T>> {
  return apiRequest<SavedCartRecord<T>>("/cart", { token: session.accessToken });
}

/** 409 when another device saved since {@code version}. */
export async function saveMyCart<T>(session: StaffSession, payload: T, version: number): Promise<SavedCartRecord<T>> {
  return apiRequest<SavedCartRecord<T>>("/cart", { method: "PUT", token: session.accessToken, body: { payload, version } });
}

export type PosDraftSummary = {
  id: string;
  label: string;
  itemCount: number;
  version: number;
  createdBy: string;
  createdByName?: string | null;
  createdAt: string;
  updatedAt: string;
};

export type PosDraftRecord<T = unknown> = PosDraftSummary & { payload: T };

export async function listPosDrafts(session: StaffSession): Promise<PosDraftSummary[]> {
  return apiRequest<PosDraftSummary[]>("/pos/drafts", { token: session.accessToken });
}

export async function getPosDraft<T>(session: StaffSession, id: string): Promise<PosDraftRecord<T>> {
  return apiRequest<PosDraftRecord<T>>(`/pos/drafts/${id}`, { token: session.accessToken });
}

export async function createPosDraft<T>(session: StaffSession, label: string, payload: T): Promise<PosDraftRecord<T>> {
  return apiRequest<PosDraftRecord<T>>("/pos/drafts", { method: "POST", token: session.accessToken, body: { label, payload } });
}

export async function updatePosDraft<T>(
  session: StaffSession,
  id: string,
  payload: T,
  version: number,
  label?: string,
): Promise<PosDraftRecord<T>> {
  return apiRequest<PosDraftRecord<T>>(`/pos/drafts/${id}`, {
    method: "PUT",
    token: session.accessToken,
    body: { label: label ?? null, payload, version },
  });
}

export async function deletePosDraft(session: StaffSession, id: string): Promise<void> {
  return apiRequest<void>(`/pos/drafts/${id}`, { method: "DELETE", token: session.accessToken });
}

/** HTTP status of a failed apiRequest, if any. */
export function errorStatus(error: unknown): number | undefined {
  return typeof error === "object" && error !== null && "status" in error && typeof (error as { status: unknown }).status === "number"
    ? (error as { status: number }).status
    : undefined;
}

// --- Order editing (module 7) -------------------------------------------------------------------------------

/** A line of the edited order. With itemId: an existing line (quantity/notes only). Without: a new line. */
export type OrderEditLine = {
  itemId?: string;
  menuItemId: string;
  quantity: number;
  notes?: string;
  modifierOptionIds?: string[];
};

export type OrderEditRequest = {
  version: number;
  items: OrderEditLine[];
  removePromo?: boolean;
  reason?: string;
  overrideToken?: string;
};

/** Server-computed outcome of an edit or its preview. */
export type OrderEditResult = {
  order: OrderRecord;
  totalBefore: string;
  totalAfter: string;
  paid: string;
  balanceDue: string;
  refund: string;
  needsApproval: boolean;
  preview: boolean;
};

export type OrderModificationLine = { itemId?: string | null; name: string; price: string; quantity: number; notes?: string | null; options?: string[] };

export type OrderModificationRecord = {
  id: string;
  editVersion: number;
  actorId?: string | null;
  actorName?: string | null;
  approvedBy?: string | null;
  reason?: string | null;
  /** What changed, e.g. "Jollof 1→2 · +1 Juice · removed Kelewele". */
  summary?: string;
  totalBefore: string;
  totalAfter: string;
  refunded: string;
  before: { items: OrderModificationLine[] };
  after: { items: OrderModificationLine[] };
  at: string;
};

export async function previewOrderEdit(session: StaffSession, orderId: string, payload: OrderEditRequest): Promise<OrderEditResult> {
  return apiRequest<OrderEditResult>(`/orders/${orderId}/items/preview`, { method: "POST", token: session.accessToken, body: payload });
}

export async function editOrderItems(session: StaffSession, orderId: string, payload: OrderEditRequest): Promise<OrderEditResult> {
  return apiRequest<OrderEditResult>(`/orders/${orderId}/items`, { method: "PUT", token: session.accessToken, body: payload });
}

export async function getOrderModifications(session: StaffSession, orderId: string): Promise<OrderModificationRecord[]> {
  return apiRequest<OrderModificationRecord[]>(`/orders/${orderId}/modifications`, { token: session.accessToken });
}

// ---- First-administrator setup ----

export type SetupStatus = { setupRequired: boolean; mode: "INITIAL" | "RECOVERY" | "COMPLETE"; tokenConfigured: boolean };

export type SetupPayload = {
  admin: { name: string; phone: string; email?: string; password: string };
  restaurant?: { name: string; address?: string; phone?: string; email?: string; currency?: string };
  branch?: { code: string; name: string };
};

export type SetupResult = { userId: string; name: string; phone: string; mode: "INITIAL" | "RECOVERY"; branchId: string | null };

export async function getSetupStatus(): Promise<SetupStatus> {
  return apiRequest<SetupStatus>("/setup/status");
}

/** Creates the first administrator. `token` is the one-time setup token (server log, or the configured SETUP_TOKEN). */
export async function completeSetup(token: string, payload: SetupPayload): Promise<SetupResult> {
  return apiRequest<SetupResult>("/setup/admin", { method: "POST", body: payload, headers: { "X-Setup-Token": token } });
}
