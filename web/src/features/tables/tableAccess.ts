/**
 * Access to a table's QR pages. After the guest enters their phone number, the server returns an access token for
 * that table only; it is kept on this device (so a refresh or reopening the QR link keeps working) and sent with every
 * request about the table. The server checks it on every request, so a stored token only ever opens what the server
 * still allows: once the party's session ends it shows nothing, and it never opens another table.
 */

export const TABLE_ACCESS_HEADER = "X-Table-Access";

/** Exactly what the guest sees when the number does not match the table's open session. */
export const TABLE_OCCUPIED_MESSAGE = "Table Occupied. Please scan a different table.";

type StoredAccess = { accessToken: string; expiresAt: string };

const PREFIX = "rm-table-access:";

function storage(): Storage | null {
  try {
    return typeof window === "undefined" ? null : window.localStorage;
  } catch {
    return null;
  }
}

export function loadTableAccess(tableToken: string): string | null {
  const store = storage();
  if (!store || !tableToken) return null;
  try {
    const raw = store.getItem(PREFIX + tableToken);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<StoredAccess>;
    if (typeof parsed.accessToken !== "string" || typeof parsed.expiresAt !== "string") return null;
    if (Date.parse(parsed.expiresAt) <= Date.now()) {
      store.removeItem(PREFIX + tableToken);
      return null;
    }
    return parsed.accessToken;
  } catch {
    return null;
  }
}

export function saveTableAccess(tableToken: string, accessToken: string, expiresAt: string): void {
  const store = storage();
  if (!store) return;
  try {
    store.setItem(PREFIX + tableToken, JSON.stringify({ accessToken, expiresAt } satisfies StoredAccess));
  } catch {
    // Blocked storage: the guest verifies again after a refresh.
  }
}

export function clearTableAccess(tableToken: string): void {
  try {
    storage()?.removeItem(PREFIX + tableToken);
  } catch {
    // nothing stored
  }
}

const GUARDED_PATH = /^\/(?:orders\/public\/dine-in\/tables|dining\/public\/tables|tables\/public)\/([^/?]+)/;

/**
 * The table QR token a request is about, when the request needs the table's access token: the token in the path of
 * the guest table endpoints, or the {@code tableToken} of a guest order.
 */
export function guardedTableToken(path: string, body?: unknown): string | null {
  const match = GUARDED_PATH.exec(path);
  if (match) {
    // "/tables/public" (the public table list) has no token segment, so it never matches here.
    return decodeURIComponent(match[1]);
  }
  if (path === "/orders/public/dine-in" && body && typeof body === "object" && "tableToken" in body) {
    const token = (body as { tableToken?: unknown }).tableToken;
    return typeof token === "string" ? token : null;
  }
  return null;
}
