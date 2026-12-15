import { apiClient } from './client';
import type { Order, OrderItem, CreateOrderRequest, Receipt, PublicOrderTracking, TableBill, TaxLine } from '../types/api';

type OrderItemResponse = {
  id: string;
  menuItemId: string;
  participantId?: string;
  name: string;
  price: string;
  quantity: number;
  notes?: string;
  modifiers?: { id: string; groupName: string; optionName: string; priceDelta: string }[];
};

type OrderResponse = {
  id: string;
  customerUserId?: string | null;
  type: Order['type'];
  status: Order['status'];
  subtotal: string;
  total: string;
  items: OrderItemResponse[];
  tableId?: string;
  tableNumber?: string;
  deliveryAddress?: string;
  notes?: string;
  createdAt: string;
  pickupCode?: string;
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

type ReceiptResponse = {
  receiptNumber: string;
  paymentId: string;
  orderId: string;
  subtotal: string;
  total: string;
  currency: string;
  paymentMethod: Receipt['paymentMethod'];
  paidAt: string;
  discountTotal?: string;
  deliveryFee?: string;
  serviceCharge?: string;
  taxTotal?: string;
  taxInclusive?: boolean;
  taxLines?: TaxLine[];
  tipAmount?: string;
};

const money = (value: string | number | undefined | null): string | undefined =>
  value === undefined || value === null ? undefined : String(value);

const taxLines = (lines: TaxLine[] | undefined): TaxLine[] | undefined =>
  lines?.map((line) => ({ ...line, rate: String(line.rate), amount: String(line.amount) }));

function toOrderItem(item: OrderItemResponse): OrderItem {
  const unitPrice = String(item.price);
  return {
    id: item.id,
    menuItemId: item.menuItemId,
    menuItemName: item.name,
    unitPrice,
    totalPrice: (parseFloat(unitPrice) * item.quantity).toFixed(2),
    quantity: item.quantity,
    participantId: item.participantId,
    notes: item.notes,
    modifiers: item.modifiers,
  };
}

function toOrder(order: OrderResponse): Order {
  return {
    id: order.id,
    customerUserId: order.customerUserId ?? null,
    type: order.type,
    status: order.status,
    subtotal: String(order.subtotal),
    total: String(order.total),
    items: order.items.map(toOrderItem),
    tableId: order.tableId,
    tableNumber: order.tableNumber,
    deliveryAddress: order.deliveryAddress,
    notes: order.notes,
    createdAt: order.createdAt,
    pickupCode: order.pickupCode,
    trackingCode: order.trackingCode ?? null,
    promoCode: order.promoCode,
    discountTotal: order.discountTotal === undefined ? undefined : String(order.discountTotal),
    loyaltyPointsRedeemed: order.loyaltyPointsRedeemed,
    loyaltyDiscount: order.loyaltyDiscount === undefined ? undefined : String(order.loyaltyDiscount),
    deliveryFee: order.deliveryFee === undefined ? undefined : String(order.deliveryFee),
    serviceCharge: money(order.serviceCharge),
    taxTotal: money(order.taxTotal),
    taxInclusive: order.taxInclusive,
    tipAmount: money(order.tipAmount),
    taxLines: taxLines(order.taxLines),
  };
}

export async function createOrder(req: CreateOrderRequest): Promise<Order> {
  const { data } = await apiClient.post<OrderResponse>('/orders', req);
  return toOrder(data);
}

/** A guest's table order: sent with the table's access token, under the phone number the guest verified. */
export async function createPublicTableOrder(req: { tableToken: string; items: CreateOrderRequest['items']; notes?: string; promoCode?: string; guestPhone?: string }): Promise<Order> {
  const { data } = await apiClient.post<OrderResponse>('/orders/public/dine-in', req);
  return toOrder(data);
}

export async function fetchMyOrders(params?: { status?: string; type?: string }): Promise<Order[]> {
  const { data } = await apiClient.get<OrderResponse[]>('/orders', { params });
  return data.map(toOrder);
}

export async function fetchOrder(id: string): Promise<Order> {
  const { data } = await apiClient.get<OrderResponse>(`/orders/${id}`);
  return toOrder(data);
}

export async function cancelOrder(id: string): Promise<void> {
  await apiClient.delete(`/orders/${id}`);
}

export async function fetchReceipt(orderId: string): Promise<Receipt> {
  const { data } = await apiClient.get<ReceiptResponse>(`/payments/orders/${orderId}/receipt`);
  return {
    receiptNumber: data.receiptNumber,
    paymentId: data.paymentId,
    orderId: data.orderId,
    subtotal: String(data.subtotal),
    total: String(data.total),
    currency: data.currency,
    paymentMethod: data.paymentMethod,
    paidAt: data.paidAt,
    discountTotal: money(data.discountTotal),
    deliveryFee: money(data.deliveryFee),
    serviceCharge: money(data.serviceCharge),
    taxTotal: money(data.taxTotal),
    taxInclusive: data.taxInclusive,
    taxLines: taxLines(data.taxLines),
    tipAmount: money(data.tipAmount),
  };
}

export async function fetchPublicTableTracking(tableToken: string): Promise<PublicOrderTracking[]> {
  const { data } = await apiClient.get<PublicOrderTracking[]>(`/orders/public/dine-in/tables/${tableToken}/tracking`);
  return data;
}

export async function fetchPublicTableBill(tableToken: string): Promise<TableBill> {
  const { data } = await apiClient.get<TableBill>(`/orders/public/dine-in/tables/${tableToken}/bill`);
  return data;
}

export type TrackStep = { stage: string; label: string; state: 'DONE' | 'CURRENT' | 'UPCOMING' };
export type OrderProgress = { stage: string; label: string; steps: TrackStep[] };

/** Customer-facing progress for a pickup/delivery order, computed by the server from the order status. */
export async function fetchOrderProgress(trackingCode: string): Promise<{ progress: OrderProgress; paymentStatus: string }> {
  const { data } = await apiClient.post<{ progress: OrderProgress; paymentStatus: string }>('/orders/public/track', { code: trackingCode });
  return data;
}
