import AsyncStorage from '@react-native-async-storage/async-storage';
import { fetchSavedCart, saveCart } from '../api/savedCart';
import { useAuthStore } from './auth';
import { useCartStore, type CartLine } from './cart';
import { fromStored, toStored, type StoredCart } from './cartFormat';

const LOCAL_KEY = 'mobile-cart-v1';
const SAVE_DELAY_MS = 1500;

type Meta = { userId: string | null; version: number; dirty: boolean; checkout?: Record<string, unknown> };

let meta: Meta = { userId: null, version: 0, dirty: false };
let applying = false;
let timer: ReturnType<typeof setTimeout> | undefined;
let started = false;

/** A table (QR) order is tied to that visit: it is not saved or shared. */
function shareable() {
  return useCartStore.getState().tableId === null;
}

function apply(lines: CartLine[]) {
  applying = true;
  try {
    useCartStore.setState({ lines });
  } finally {
    applying = false;
  }
}

async function persistLocal() {
  try {
    await AsyncStorage.setItem(LOCAL_KEY, JSON.stringify({ cart: toStored(useCartStore.getState().lines), meta }));
  } catch {
    /* best effort */
  }
}

async function pushToServer() {
  const userId = useAuthStore.getState().userId;
  if (!userId || useAuthStore.getState().role !== 'CUSTOMER' || !shareable()) return;
  try {
    const saved = await saveCart(toStored(useCartStore.getState().lines, meta.checkout), meta.userId === userId ? meta.version : 0);
    meta = { ...meta, userId, version: saved.version, dirty: false };
  } catch (e: any) {
    if (e?.response?.status !== 409) return;
    // Another device saved first: take its cart rather than overwrite it.
    const latest = await fetchSavedCart<StoredCart>().catch(() => null);
    if (latest) {
      meta = { userId, version: latest.version, dirty: false, checkout: latest.payload?.checkout };
      apply(fromStored(latest.payload));
    }
  }
  void persistLocal();
}

/** On sign-in: keep a cart built on this device since the last sync, otherwise load the saved one. */
async function syncOnSignIn(userId: string) {
  const server = await fetchSavedCart<StoredCart>().catch(() => null);
  if (!server) return;
  const local = useCartStore.getState().lines;
  const sameUser = meta.userId === userId;
  const localChanged = local.length > 0 && shareable() && (!sameUser || meta.dirty || server.version === 0);
  const serverLines = fromStored(server.payload);
  if (localChanged && (sameUser || serverLines.length === 0)) {
    meta = { userId, version: server.version, dirty: true, checkout: server.payload?.checkout };
    await pushToServer();
  } else if (server.version > 0 && shareable() && (!sameUser || meta.version !== server.version)) {
    meta = { userId, version: server.version, dirty: false, checkout: server.payload?.checkout };
    apply(serverLines);
    void persistLocal();
  } else {
    meta = { ...meta, userId, version: server.version, checkout: server.payload?.checkout };
  }
}

/**
 * Starts keeping the pickup/delivery cart: on the device (survives restarts) and, for signed-in customers, on the
 * server so it is the same cart on the website. Call once at app start.
 */
export async function startCartSync() {
  if (started) return;
  started = true;
  try {
    const raw = await AsyncStorage.getItem(LOCAL_KEY);
    if (raw) {
      const saved = JSON.parse(raw) as { cart?: StoredCart; meta?: Meta };
      if (saved.meta) meta = saved.meta;
      if (useCartStore.getState().lines.length === 0 && shareable()) apply(fromStored(saved.cart));
    }
  } catch {
    /* start empty */
  }

  useCartStore.subscribe((state, previous) => {
    if (applying || state.lines === previous.lines || !shareable()) return;
    meta = { ...meta, dirty: true };
    void persistLocal();
    if (timer) clearTimeout(timer);
    timer = setTimeout(() => void pushToServer(), SAVE_DELAY_MS);
  });

  const check = () => {
    const { isAuthenticated, userId, role } = useAuthStore.getState();
    if (isAuthenticated && userId && role === 'CUSTOMER') void syncOnSignIn(userId);
  };
  check();
  useAuthStore.subscribe((state, previous) => {
    if (state.userId !== previous.userId || state.isAuthenticated !== previous.isAuthenticated) check();
  });
}
