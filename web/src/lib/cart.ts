"use client";

import { useSyncExternalStore } from "react";

/** A line in the web pickup/delivery cart. Prices are display-only; the server re-prices on quote/order. */
export type CartLine = {
  key: string;
  menuItemId: string;
  name: string;
  imageUrl?: string | null;
  unitPrice: number;
  quantity: number;
  notes?: string;
  modifierOptionIds: string[];
  modifierLabels: string[];
};

const STORAGE_KEY = "web-cart-v1";
const EMPTY: CartLine[] = [];
let cache: CartLine[] | null = null;
const listeners = new Set<() => void>();

function read(): CartLine[] {
  if (cache) return cache;
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    cache = raw ? (JSON.parse(raw) as CartLine[]) : [];
  } catch {
    cache = [];
  }
  return cache;
}

function write(lines: CartLine[]) {
  cache = lines;
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(lines));
  } catch {
    /* cart lives for this tab only */
  }
  listeners.forEach((listener) => listener());
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  const onStorage = (event: StorageEvent) => {
    if (event.key === STORAGE_KEY) {
      cache = null;
      listener();
    }
  };
  window.addEventListener("storage", onStorage);
  return () => {
    listeners.delete(listener);
    window.removeEventListener("storage", onStorage);
  };
}

export function useCart(): CartLine[] {
  return useSyncExternalStore(subscribe, read, () => EMPTY);
}

function lineKey(menuItemId: string, optionIds: string[], notes?: string) {
  return [menuItemId, [...optionIds].sort().join("+"), notes?.trim() ?? ""].join("|");
}

export const cart = {
  add(line: Omit<CartLine, "key">) {
    const key = lineKey(line.menuItemId, line.modifierOptionIds, line.notes);
    const lines = read();
    const existing = lines.find((l) => l.key === key);
    write(existing
      ? lines.map((l) => (l.key === key ? { ...l, quantity: Math.min(99, l.quantity + line.quantity) } : l))
      : [...lines, { ...line, key }]);
  },
  setQuantity(key: string, quantity: number) {
    write(quantity <= 0 ? read().filter((l) => l.key !== key) : read().map((l) => (l.key === key ? { ...l, quantity: Math.min(99, quantity) } : l)));
  },
  clear() {
    write([]);
  },
};

/* ------------------------------------------------------------------ checkout choices */

/**
 * What the customer chose at checkout, kept with the cart so it survives navigation and reloads. Display state only:
 * the server re-validates zone, address, promo and tip when quoting and placing the order. No payment details.
 */
export type CheckoutDraft = {
  type: "PICKUP" | "DELIVERY";
  zoneId: string;
  addressId: string;
  address: string;
  notes: string;
  promoCode: string;
  tip: number;
  method: "MOBILE_MONEY" | "CARD";
};

export const EMPTY_CHECKOUT: CheckoutDraft = {
  type: "PICKUP",
  zoneId: "",
  addressId: "new",
  address: "",
  notes: "",
  promoCode: "",
  tip: 0,
  method: "MOBILE_MONEY",
};

const CHECKOUT_KEY = "web-checkout-v1";
let checkoutCache: CheckoutDraft | null = null;
const checkoutListeners = new Set<() => void>();

function readCheckout(): CheckoutDraft {
  if (checkoutCache) return checkoutCache;
  try {
    const raw = window.localStorage.getItem(CHECKOUT_KEY);
    checkoutCache = raw ? { ...EMPTY_CHECKOUT, ...(JSON.parse(raw) as Partial<CheckoutDraft>) } : EMPTY_CHECKOUT;
  } catch {
    checkoutCache = EMPTY_CHECKOUT;
  }
  return checkoutCache;
}

function writeCheckout(next: CheckoutDraft) {
  checkoutCache = next;
  try {
    window.localStorage.setItem(CHECKOUT_KEY, JSON.stringify(next));
  } catch {
    /* kept for this tab only */
  }
  checkoutListeners.forEach((listener) => listener());
}

function subscribeCheckout(listener: () => void) {
  checkoutListeners.add(listener);
  const onStorage = (event: StorageEvent) => {
    if (event.key === CHECKOUT_KEY) {
      checkoutCache = null;
      listener();
    }
  };
  window.addEventListener("storage", onStorage);
  return () => {
    checkoutListeners.delete(listener);
    window.removeEventListener("storage", onStorage);
  };
}

export function useCheckoutDraft(): CheckoutDraft {
  return useSyncExternalStore(subscribeCheckout, readCheckout, () => EMPTY_CHECKOUT);
}

export const checkout = {
  read(): CheckoutDraft {
    return readCheckout();
  },
  patch(changes: Partial<CheckoutDraft>) {
    writeCheckout({ ...readCheckout(), ...changes });
  },
  reset() {
    writeCheckout(EMPTY_CHECKOUT);
  },
};

/* ------------------------------------------------------------------ server mirror */

/** The cart as stored on the server for signed-in customers (`PUT /cart`). */
export type StoredCart = { v: 1; lines: CartLine[]; checkout: CheckoutDraft };

export function cartSnapshot(): StoredCart {
  return { v: 1, lines: read(), checkout: readCheckout() };
}

/** Replaces the local cart with one loaded from the server (malformed parts are dropped). */
export function restoreCart(stored: Partial<StoredCart> | null | undefined) {
  const lines = Array.isArray(stored?.lines)
    ? stored.lines.filter(
        (l): l is CartLine =>
          !!l && typeof l.key === "string" && typeof l.menuItemId === "string" && Number.isFinite(l.quantity) && l.quantity > 0,
      )
    : [];
  // Lines may come from the app: give them this site's identity so adding the same dish again merges with them.
  const merged = new Map<string, CartLine>();
  for (const l of lines) {
    const optionIds = l.modifierOptionIds ?? [];
    const key = lineKey(l.menuItemId, optionIds, l.notes);
    const existing = merged.get(key);
    const quantity = Math.min(99, Math.floor(l.quantity) + (existing?.quantity ?? 0));
    merged.set(key, { ...(existing ?? l), key, quantity, modifierOptionIds: optionIds, modifierLabels: l.modifierLabels ?? [] });
  }
  write([...merged.values()]);
  writeCheckout({ ...EMPTY_CHECKOUT, ...(stored?.checkout ?? {}) });
}

/** Called on every local change to the cart or checkout choices. */
export function onCartChange(listener: () => void) {
  listeners.add(listener);
  checkoutListeners.add(listener);
  return () => {
    listeners.delete(listener);
    checkoutListeners.delete(listener);
  };
}

export function cartCount(lines: CartLine[]) {
  return lines.reduce((sum, l) => sum + l.quantity, 0);
}

export function cartSubtotal(lines: CartLine[]) {
  return lines.reduce((sum, l) => sum + l.unitPrice * l.quantity, 0);
}
