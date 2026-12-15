import AsyncStorage from '@react-native-async-storage/async-storage';

/**
 * Access to a table's guest pages. After the guest enters their phone number for a scanned table, the server returns
 * an access token for that table only; it is kept on the device and sent with every request about the table. The
 * server checks it each time, so it only ever opens what the server still allows.
 */
export const TABLE_ACCESS_HEADER = 'X-Table-Access';

/** Exactly what the guest sees when the number does not match the table's open session. */
export const TABLE_OCCUPIED_MESSAGE = 'Table Occupied. Please scan a different table.';

export type StoredTableAccess = { accessToken: string; expiresAt: string; phone: string };

const PREFIX = 'tableAccess:';

export async function loadTableAccess(tableToken: string): Promise<StoredTableAccess | null> {
  if (!tableToken) return null;
  try {
    const raw = await AsyncStorage.getItem(PREFIX + tableToken);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<StoredTableAccess>;
    if (typeof parsed.accessToken !== 'string' || typeof parsed.expiresAt !== 'string' || typeof parsed.phone !== 'string') {
      return null;
    }
    if (Date.parse(parsed.expiresAt) <= Date.now()) {
      await AsyncStorage.removeItem(PREFIX + tableToken);
      return null;
    }
    return parsed as StoredTableAccess;
  } catch {
    return null;
  }
}

export async function saveTableAccess(tableToken: string, access: StoredTableAccess): Promise<void> {
  await AsyncStorage.setItem(PREFIX + tableToken, JSON.stringify(access));
}

export async function clearTableAccess(tableToken: string): Promise<void> {
  await AsyncStorage.removeItem(PREFIX + tableToken);
}

const GUARDED_PATH = /^\/(?:orders\/public\/dine-in\/tables|dining\/public\/tables|tables\/public)\/([^/?]+)/;

/**
 * The table QR token a request is about when it needs the table's access token: the token in the path of the guest
 * table endpoints, or the tableToken of a table order (guest or signed-in customer).
 */
export function guardedTableToken(url: string | undefined, data: unknown): string | null {
  const path = (url ?? '').replace(/^https?:\/\/[^/]+/, '');
  const match = GUARDED_PATH.exec(path);
  if (match) return decodeURIComponent(match[1]);
  if (path === '/orders/public/dine-in' || path === '/orders') {
    let body = data;
    if (typeof body === 'string') {
      try {
        body = JSON.parse(body);
      } catch {
        return null;
      }
    }
    const token = body && typeof body === 'object' ? (body as { tableToken?: unknown }).tableToken : undefined;
    return typeof token === 'string' && token ? token : null;
  }
  return null;
}
