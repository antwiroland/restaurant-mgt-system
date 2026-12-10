import type { OrderEditLine, OrderEditRequest, OrderRecord, StaffRole } from "@/lib/apiClient";

/**
 * A line in the Edit Order modal. Existing lines keep the price they were sold at; new lines show today's price as
 * an estimate only — the totals shown come from the server preview.
 */
export type EditLine = {
  key: string;
  itemId?: string;
  menuItemId: string;
  name: string;
  unitPrice: number;
  quantity: number;
  notes: string;
  options: string[];
  modifierOptionIds?: string[];
  /** Quantity when the modal opened (existing lines), to tell what was reduced. */
  originalQuantity?: number;
};

const EDITABLE = new Set<OrderRecord["status"]>(["PENDING", "CONFIRMED", "PREPARING"]);

/** Why this order cannot be edited from here, or null when it can. Mirrors the server's checks. */
export function editBlockedReason(order: OrderRecord, role: StaffRole | undefined): string | null {
  if (role !== "ADMIN" && role !== "MANAGER" && role !== "CASHIER") return "Only staff at the till can edit orders.";
  if (order.voidedAt || !EDITABLE.has(order.status)) return `This order is ${order.status.toLowerCase().replace(/_/g, " ")} and can no longer be changed.`;
  if (order.diningOrderId) return "This order is part of a course meal. Change it from the table's courses.";
  if (order.groupSessionId) return "Group orders cannot be edited after they are placed.";
  return null;
}

/** Cashiers need a manager for orders being prepared and for taking items off once the kitchen has the order. */
export function approvalLikely(order: OrderRecord, lines: EditLine[], role: StaffRole | undefined): boolean {
  if (role !== "CASHIER") return false;
  if (order.status === "PREPARING") return true;
  return order.status !== "PENDING" && reducesItems(order, lines);
}

export function toEditLines(order: OrderRecord): EditLine[] {
  return order.items.map((item) => ({
    key: item.id,
    itemId: item.id,
    menuItemId: item.menuItemId,
    name: item.name,
    unitPrice: Number.parseFloat(item.price),
    quantity: item.quantity,
    notes: item.notes ?? "",
    options: (item.modifiers ?? []).map((m) => m.optionName),
    originalQuantity: item.quantity,
  }));
}

export function reducesItems(order: OrderRecord, lines: EditLine[]): boolean {
  const kept = new Map(lines.filter((l) => l.itemId).map((l) => [l.itemId as string, l.quantity]));
  return order.items.some((item) => !kept.has(item.id) || (kept.get(item.id) ?? 0) < item.quantity);
}

export function hasChanges(order: OrderRecord, lines: EditLine[], removePromo: boolean): boolean {
  if (removePromo && order.promoCode) return true;
  if (lines.some((l) => !l.itemId)) return true;
  if (lines.length !== order.items.length) return true;
  const byId = new Map(order.items.map((item) => [item.id, item]));
  return lines.some((l) => {
    const item = byId.get(l.itemId as string);
    return !item || item.quantity !== l.quantity || (item.notes ?? "") !== l.notes.trim();
  });
}

export function buildEditRequest(
  order: OrderRecord,
  lines: EditLine[],
  extras: { removePromo?: boolean; reason?: string; overrideToken?: string } = {},
): OrderEditRequest {
  const items: OrderEditLine[] = lines.map((l) =>
    l.itemId
      ? { itemId: l.itemId, menuItemId: l.menuItemId, quantity: l.quantity, notes: l.notes.trim() || undefined }
      : { menuItemId: l.menuItemId, quantity: l.quantity, notes: l.notes.trim() || undefined, modifierOptionIds: l.modifierOptionIds ?? [] },
  );
  return {
    version: order.editVersion ?? 0,
    items,
    removePromo: extras.removePromo || undefined,
    reason: extras.reason?.trim() || undefined,
    overrideToken: extras.overrideToken || undefined,
  };
}

/** Rough subtotal while the preview loads; never sent to the server. */
export function estimateSubtotal(lines: EditLine[]): number {
  return Math.round(lines.reduce((sum, l) => sum + l.unitPrice * l.quantity, 0) * 100) / 100;
}

export function clampQuantity(value: number): number {
  if (!Number.isFinite(value)) return 1;
  return Math.min(999, Math.max(1, Math.round(value)));
}

let counter = 0;
export function newLineKey(): string {
  counter += 1;
  return `new-${Date.now().toString(36)}-${counter}`;
}
