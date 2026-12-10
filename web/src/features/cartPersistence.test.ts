import { afterEach, describe, expect, it } from "vitest";
import { EMPTY_CHECKOUT, cart, cartSnapshot, checkout, restoreCart } from "@/lib/cart";

describe("web cart persistence", () => {
  afterEach(() => {
    cart.clear();
    checkout.reset();
  });

  it("snapshots lines with checkout choices and restores them", () => {
    cart.add({ menuItemId: "m1", name: "Waakye", unitPrice: 35, quantity: 2, modifierOptionIds: [], modifierLabels: [] });
    checkout.patch({ type: "DELIVERY", zoneId: "z1", notes: "Gate 2", tip: 5 });
    const snap = cartSnapshot();
    expect(snap.lines).toHaveLength(1);
    expect(snap.checkout).toMatchObject({ type: "DELIVERY", zoneId: "z1", notes: "Gate 2", tip: 5 });

    cart.clear();
    checkout.reset();
    restoreCart(snap);
    expect(cartSnapshot()).toEqual(snap);
  });

  it("drops malformed lines and fills missing checkout fields", () => {
    restoreCart({
      lines: [
        { key: "k", menuItemId: "m1", name: "Kelewele", unitPrice: 10, quantity: 150, modifierOptionIds: [], modifierLabels: [] },
        { key: "bad", quantity: -1 } as never,
      ],
      checkout: { type: "PICKUP" } as never,
    });
    const snap = cartSnapshot();
    expect(snap.lines).toHaveLength(1);
    expect(snap.lines[0].quantity).toBe(99);
    expect(snap.checkout).toEqual({ ...EMPTY_CHECKOUT, type: "PICKUP" });
  });
});
