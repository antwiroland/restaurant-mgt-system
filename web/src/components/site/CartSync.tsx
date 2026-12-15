"use client";

import { useEffect, useRef } from "react";
import { useStaffSession } from "@/components/SessionProvider";
import { errorStatus, getMyCart, saveMyCart } from "@/lib/apiClient";
import { cartSnapshot, onCartChange, restoreCart, type StoredCart } from "@/lib/cart";

const META_KEY = "web-cart-sync-v1";
const SAVE_DELAY_MS = 1200;

type SyncMeta = { userId: string; version: number; dirty: boolean };

function readMeta(): SyncMeta | null {
  try {
    const raw = window.localStorage.getItem(META_KEY);
    return raw ? (JSON.parse(raw) as SyncMeta) : null;
  } catch {
    return null;
  }
}

function writeMeta(meta: SyncMeta) {
  try {
    window.localStorage.setItem(META_KEY, JSON.stringify(meta));
  } catch {
    /* sync state is best effort */
  }
}

function isEmpty(cart: Partial<StoredCart> | null | undefined) {
  return !cart || !Array.isArray(cart.lines) || cart.lines.length === 0;
}

/**
 * Mirrors a signed-in customer's cart to the server so it follows them to other devices (web and the app) and
 * survives signing out. Rules:
 * - Signing in: a cart changed on this device since the last sync (or the only one with items) is kept and saved;
 *   otherwise the saved cart is loaded.
 * - Each change is saved shortly after, guarded by the version: if another device saved first, the newer saved cart
 *   is loaded rather than overwritten.
 * Guests keep the cart in this browser only. Prices are re-quoted by the server whatever the cart says.
 */
export function CartSync() {
  const { session, authenticatedFetch } = useStaffSession();
  const userId = session?.user.role === "CUSTOMER" ? session.user.id : null;
  const applying = useRef(false);

  useEffect(() => {
    if (!userId) return;
    let active = true;
    let timer: number | undefined;

    const adopt = (payload: Partial<StoredCart> | null | undefined, version: number) => {
      applying.current = true;
      try {
        restoreCart(payload);
      } finally {
        applying.current = false;
      }
      writeMeta({ userId, version, dirty: false });
    };

    const save = async () => {
      const meta = readMeta();
      const version = meta && meta.userId === userId ? meta.version : 0;
      try {
        const saved = await authenticatedFetch((s) => saveMyCart(s, cartSnapshot(), version));
        if (active) writeMeta({ userId, version: saved.version, dirty: false });
      } catch (err) {
        if (!active || errorStatus(err) !== 409) return;
        // Another device saved first: take its cart.
        const latest = await authenticatedFetch((s) => getMyCart<StoredCart>(s)).catch(() => null);
        if (active && latest) adopt(latest.payload, latest.version);
      }
    };

    const start = async () => {
      const server = await authenticatedFetch((s) => getMyCart<StoredCart>(s)).catch(() => null);
      if (!active || !server) return;
      const meta = readMeta();
      const local = cartSnapshot();
      const sameUser = meta?.userId === userId;
      const localChanged = !isEmpty(local) && (!sameUser || meta?.dirty || server.version === 0);
      if (localChanged && (sameUser || isEmpty(server.payload))) {
        writeMeta({ userId, version: server.version, dirty: true });
        await save();
      } else if (server.version > 0 && (!sameUser || meta?.version !== server.version)) {
        adopt(server.payload, server.version);
      } else if (!sameUser) {
        writeMeta({ userId, version: server.version, dirty: false });
      }
    };

    void start();
    const unsubscribe = onCartChange(() => {
      if (applying.current) return;
      const meta = readMeta();
      writeMeta({ userId, version: meta && meta.userId === userId ? meta.version : 0, dirty: true });
      window.clearTimeout(timer);
      timer = window.setTimeout(() => void save(), SAVE_DELAY_MS);
    });
    return () => {
      active = false;
      window.clearTimeout(timer);
      unsubscribe();
    };
  }, [authenticatedFetch, userId]);

  return null;
}
