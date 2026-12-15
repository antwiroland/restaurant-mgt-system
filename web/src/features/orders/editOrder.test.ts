import { describe, expect, it } from "vitest";
import type { OrderRecord } from "@/lib/apiClient";
import {
  approvalLikely,
  buildEditRequest,
  clampQuantity,
  editBlockedReason,
  hasChanges,
  reducesItems,
  toEditLines,
  type EditLine,
} from "./editOrder";

function order(overrides: Partial<OrderRecord> = {}): OrderRecord {
  return {
    id: "o1",
    type: "PICKUP",
    status: "CONFIRMED",
    subtotal: "40.00",
    total: "40.00",
    createdAt: "2026-12-10T10:00:00Z",
    editVersion: 2,
    items: [
      { id: "i1", menuItemId: "m1", name: "Jollof", price: "20.00", quantity: 1 },
      { id: "i2", menuItemId: "m2", name: "Kelewele", price: "10.00", quantity: 2, notes: "spicy" },
    ],
    ...overrides,
  };
}

const juice: EditLine = { key: "n1", menuItemId: "m3", name: "Juice", unitPrice: 8, quantity: 1, notes: " ", options: [], modifierOptionIds: ["opt"] };

describe("edit order helpers", () => {
  it("blocks closed, course and group orders and non-till roles", () => {
    expect(editBlockedReason(order(), "CASHIER")).toBeNull();
    expect(editBlockedReason(order({ status: "READY" }), "MANAGER")).toMatch(/ready/);
    expect(editBlockedReason(order({ voidedAt: "2026-12-10T11:00:00Z" }), "ADMIN")).not.toBeNull();
    expect(editBlockedReason(order({ diningOrderId: "d1" }), "ADMIN")).toMatch(/course/);
    expect(editBlockedReason(order({ groupSessionId: "g1" }), "ADMIN")).toMatch(/Group/);
    expect(editBlockedReason(order(), "RIDER")).not.toBeNull();
  });

  it("detects changes and reductions", () => {
    const o = order();
    const lines = toEditLines(o);
    expect(hasChanges(o, lines, false)).toBe(false);
    expect(hasChanges(o, lines, true)).toBe(false); // no promo to remove
    expect(hasChanges(order({ promoCode: "BIG5" }), lines, true)).toBe(true);
    expect(hasChanges(o, [...lines, juice], false)).toBe(true);
    expect(reducesItems(o, [...lines, juice])).toBe(false);
    expect(reducesItems(o, [lines[0]])).toBe(true);
    expect(reducesItems(o, [lines[0], { ...lines[1], quantity: 1 }])).toBe(true);
    expect(hasChanges(o, [lines[0], { ...lines[1], notes: "mild" }], false)).toBe(true);
  });

  it("expects approval only where a cashier needs a manager", () => {
    const o = order();
    const fewer = [toEditLines(o)[0]];
    expect(approvalLikely(o, fewer, "CASHIER")).toBe(true);
    expect(approvalLikely(o, fewer, "MANAGER")).toBe(false);
    expect(approvalLikely(order({ status: "PENDING" }), fewer, "CASHIER")).toBe(false);
    expect(approvalLikely(order({ status: "PREPARING" }), [...toEditLines(o), juice], "CASHIER")).toBe(true);
  });

  it("builds the request the server expects: no prices, version echoed", () => {
    const o = order();
    const request = buildEditRequest(o, [...toEditLines(o), juice], { reason: "  added drink ", overrideToken: "" });
    expect(request.version).toBe(2);
    expect(request.reason).toBe("added drink");
    expect(request.overrideToken).toBeUndefined();
    expect(request.items[1]).toEqual({ itemId: "i2", menuItemId: "m2", quantity: 2, notes: "spicy" });
    expect(request.items[2]).toEqual({ menuItemId: "m3", quantity: 1, notes: undefined, modifierOptionIds: ["opt"] });
    expect(JSON.stringify(request)).not.toMatch(/price/i);
  });

  it("keeps quantities within 1–999", () => {
    expect(clampQuantity(0)).toBe(1);
    expect(clampQuantity(1200)).toBe(999);
    expect(clampQuantity(Number.NaN)).toBe(1);
    expect(clampQuantity(2.6)).toBe(3);
  });
});
