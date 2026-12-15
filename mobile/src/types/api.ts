export type Role = 'ADMIN' | 'MANAGER' | 'CASHIER' | 'CUSTOMER';

export type AuthResponse = {
  id: string;
  name: string;
  phone: string;
  role: Role;
  accessToken: string;
  refreshToken: string;
};

export type LoginResponse = {
  accessToken: string;
  refreshToken: string;
  expiresIn: number;
  user: { id: string; name: string; role: Role };
};

export type CurrentUser = {
  id: string;
  name: string;
  phone: string;
  email?: string | null;
  role: Role;
  active: boolean;
  branchId?: string | null;
  branchName?: string | null;
};

export type MenuCategory = {
  id: string;
  name: string;
  description?: string;
  displayOrder: number;
  items: MenuItem[];
};

export type MenuItem = {
  id: string;
  name: string;
  description: string;
  price: string;
  imageUrl?: string;
  available: boolean;
  categoryId: string;
};

export type MenuModifierOption = {
  id: string;
  name: string;
  priceDelta: string;
};

export type MenuModifierGroup = {
  id: string;
  name: string;
  selectionType: 'SINGLE' | 'MULTIPLE';
  required: boolean;
  minSelect?: number;
  maxSelect?: number;
  options: MenuModifierOption[];
};

export type Table = {
  id: string;
  number: string;
  capacity: number;
  zone: string;
  status: 'AVAILABLE' | 'OCCUPIED' | 'RESERVED' | 'CLOSED';
  qrToken: string;
};

export type TableScanResult = {
  tableId: string;
  tableNumber: string;
  status: string;
  /** Another party's orders are open at the table: the guest must enter the phone number on them first. */
  requiresVerification?: boolean;
};

export type TableAccessGrant = {
  accessToken: string;
  expiresAt: string;
  tableNumber: string;
  joinedExistingSession: boolean;
};

export type OrderItem = {
  id: string;
  menuItemId: string;
  menuItemName: string;
  quantity: number;
  unitPrice: string;
  totalPrice: string;
  participantId?: string;
  notes?: string;
  modifiers?: { id: string; groupName: string; optionName: string; priceDelta: string }[];
};

export type OrderType = 'DINE_IN' | 'PICKUP' | 'DELIVERY';
export type OrderStatus = 'PENDING' | 'CONFIRMED' | 'PREPARING' | 'READY' | 'OUT_FOR_DELIVERY' | 'DELIVERED' | 'COMPLETED' | 'CANCELLED' | 'VOIDED';

export type Order = {
  id: string;
  customerUserId?: string | null;
  status: OrderStatus;
  type: OrderType;
  subtotal: string;
  total: string;
  items: OrderItem[];
  tableId?: string;
  tableNumber?: string;
  deliveryAddress?: string;
  notes?: string;
  createdAt: string;
  pickupCode?: string;
  /** "TRK-XXXX-XXXX" for pickup/delivery orders. */
  trackingCode?: string | null;
  promoCode?: string | null;
  discountTotal?: string;
  loyaltyPointsRedeemed?: number;
  loyaltyDiscount?: string;
  deliveryFee?: string;
  serviceCharge?: string;
  taxTotal?: string;
  taxInclusive?: boolean;
  tipAmount?: string;
  taxLines?: TaxLine[];
};

export type TaxLine = { code: string; name: string; rate: string; amount: string };

export type BillingConfig = {
  serviceChargePercent: string;
  serviceChargeDineInOnly: boolean;
  pricesIncludeTax: boolean;
  taxDeliveryFee: boolean;
  tipsEnabled: boolean;
  taxes: { id: string; code: string; name: string; rate: string; compound: boolean; displayOrder: number; active: boolean }[];
};

export type PaymentSplit = {
  id: string;
  orderId: string;
  participantId?: string | null;
  userId?: string | null;
  displayName: string;
  amount: string;
  status: 'PENDING' | 'PAID' | 'CANCELLED';
  paymentId?: string | null;
  paidAt?: string | null;
};

export type Feedback = {
  id: string;
  orderId: string;
  rating: number;
  foodRating?: number | null;
  serviceRating?: number | null;
  deliveryRating?: number | null;
  comment?: string | null;
  response?: string | null;
  respondedAt?: string | null;
  createdAt: string;
};

export type FeedbackRequest = {
  rating: number;
  foodRating?: number;
  serviceRating?: number;
  deliveryRating?: number;
  comment?: string;
  guestName?: string;
};

export type CreateOrderRequest = {
  type: OrderType;
  tableId?: string;
  tableToken?: string;
  items: { menuItemId: string; quantity: number; notes?: string; modifierOptionIds?: string[] }[];
  promoCode?: string;
  loyaltyPointsToRedeem?: number;
  deliveryZoneId?: string;
  groupSessionId?: string;
  deliveryAddress?: string;
  notes?: string;
  tipAmount?: number;
};

export type PaymentMethod = 'MOBILE_MONEY' | 'CARD';
export type PaymentStatus = 'INITIATED' | 'PENDING' | 'SUCCESS' | 'FAILED' | 'REFUNDED' | 'VOIDED';

export type Payment = {
  id: string;
  orderId: string;
  amount: string;
  status: PaymentStatus;
  method: PaymentMethod;
  providerMessage?: string;
  paidAt?: string;
};

export type PaymentInitiateResponse = {
  paymentId: string;
  status: PaymentStatus;
  paystackReference: string;
  authorizationUrl: string;
  message: string;
};

export type Receipt = {
  receiptNumber: string;
  paymentId: string;
  orderId: string;
  subtotal: string;
  total: string;
  currency: string;
  paymentMethod: PaymentMethod;
  paidAt: string;
  discountTotal?: string;
  deliveryFee?: string;
  serviceCharge?: string;
  taxTotal?: string;
  taxInclusive?: boolean;
  taxLines?: TaxLine[];
  tipAmount?: string;
};

export type Reservation = {
  id: string;
  customerName: string;
  customerPhone: string;
  tableId: string;
  tableNumber: string;
  partySize: number;
  reservedAt: string;
  durationMins: number;
  notes?: string;
  status: ReservationStatus;
  /** Non-secret label, e.g. "R-7KQ4M2". */
  reference?: string;
  /** "RSV-XXXXX-XXXXX": returned when booking and to the signed-in owner. */
  manageCode?: string | null;
  cancelledAt?: string | null;
  depositRequired?: number;
  depositStatus?: DepositStatus;
  /** PENDING_PAYMENT only: released if the deposit is not paid by then. */
  paymentDueBy?: string | null;
};

export type ReservationStatus =
  | 'PENDING_PAYMENT'
  | 'PENDING'
  | 'CONFIRMED'
  | 'SEATED'
  | 'COMPLETED'
  | 'NO_SHOW'
  | 'CANCELLED';

export type DepositStatus = 'NONE' | 'DUE' | 'PAID' | 'APPLIED' | 'REFUNDED' | 'RETAINED' | 'PARTIALLY_REFUNDED';

export type CancellationQuote = { free: boolean; refund: number; fee: number; kept: number; owed: number };

/** A reservation's deposit, from the server's ledger. */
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
  refundDue: boolean;
  policy: string;
  ifCancelledNow?: CancellationQuote | null;
};

/** What the holder of a reservation code sees (no internal ids; phone masked). */
export type PublicReservation = {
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

export type CreateReservationRequest = {
  tableId: string;
  customerName: string;
  customerPhone: string;
  partySize: number;
  reservedAt: string;
  durationMins: number;
  notes?: string;
};


export type GroupSession = {
  sessionId: string;
  sessionCode: string;
  status: 'OPEN' | 'COMPLETED' | 'CANCELLED';
};

export type GroupSessionItem = {
  id: string;
  menuItemId: string;
  menuItemName: string;
  quantity: number;
  /** Unit price including the chosen modifiers. */
  unitPrice: string;
  totalPrice: string;
  notes?: string;
  modifiers: { id: string; groupName: string; optionName: string; priceDelta: string }[];
};

export type GroupSessionDetail = {
  sessionCode: string;
  status: 'OPEN' | 'COMPLETED' | 'CANCELLED';
  /** Set once the group cart has been placed as an order. */
  orderId?: string | null;
  hostUserId?: string | null;
  participants: {
    participantId: string;
    userId?: string | null;
    displayName: string;
    items: GroupSessionItem[];
    subtotal: string;
  }[];
  groupTotal: string;
};

export type LoyaltyBalance = {
  customerId: string;
  points: number;
};

export type LoyaltyTransaction = {
  id: string;
  points: number;
  type: 'EARN' | 'REDEEM';
  orderId: string;
  createdAt: string;
};

export type CustomerAddress = {
  id: string;
  label: string;
  addressLine: string;
  city?: string;
  landmark?: string;
  isDefault: boolean;
};

export type CustomerProfileUpdateRequest = {
  name: string;
  email?: string;
  phone: string;
};

export type CustomerAddressRequest = {
  label: string;
  addressLine: string;
  city?: string;
  landmark?: string;
  isDefault: boolean;
};

export type PublicOrderTracking = {
  orderId: string;
  tableNumber: string;
  status: OrderStatus;
  notes?: string;
  cancelReason?: string;
  createdAt: string;
  updatedAt: string;
};

export type TableBill = {
  tableId: string;
  tableNumber: string;
  tableStatus: Table['status'];
  activeOrderCount: number;
  totalOrdered: string;
  totalPaid: string;
  outstandingTotal: string;
};

export type PromoValidation = {
  code: string;
  discountType: 'PERCENTAGE' | 'FLAT' | 'FREE_DELIVERY';
  discountValue: string;
  valid: boolean;
  /** Only some dishes are discounted; the checkout quote shows the exact amount. */
  itemScoped?: boolean;
};

export type ApiError = {
  status: number;
  error: string;
  message: string;
  timestamp: string;
};
