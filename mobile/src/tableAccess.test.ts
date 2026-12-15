import { beforeEach, describe, expect, it, vi } from 'vitest';

const store = vi.hoisted(() => new Map<string, string>());
vi.mock('@react-native-async-storage/async-storage', () => ({
  default: {
    getItem: vi.fn(async (key: string) => store.get(key) ?? null),
    setItem: vi.fn(async (key: string, value: string) => void store.set(key, value)),
    removeItem: vi.fn(async (key: string) => void store.delete(key)),
  },
}));

import { clearTableAccess, guardedTableToken, loadTableAccess, saveTableAccess } from './tableAccess';

describe('table access on the phone', () => {
  beforeEach(() => store.clear());

  it('knows which requests are about a table', () => {
    expect(guardedTableToken('/orders/public/dine-in/tables/tok-1/bill', undefined)).toBe('tok-1');
    expect(guardedTableToken('http://10.0.2.2:8080/orders/public/dine-in/tables/tok-1/tracking', undefined)).toBe('tok-1');
    expect(guardedTableToken('/tables/public/tok-2/requests', undefined)).toBe('tok-2');
    expect(guardedTableToken('/orders/public/dine-in', { tableToken: 'tok-3' })).toBe('tok-3');
    expect(guardedTableToken('/orders', JSON.stringify({ type: 'DINE_IN', tableToken: 'tok-4' }))).toBe('tok-4');
    expect(guardedTableToken('/orders', { type: 'PICKUP' })).toBeNull();
    expect(guardedTableToken('/tables/scan', { qrToken: 'tok-5' })).toBeNull();
    expect(guardedTableToken('/menu/items', undefined)).toBeNull();
  });

  it('keeps the access per table until it expires', async () => {
    await saveTableAccess('tok-a', { accessToken: 'a', expiresAt: new Date(Date.now() + 60_000).toISOString(), phone: '0244000111' });
    await saveTableAccess('tok-b', { accessToken: 'b', expiresAt: new Date(Date.now() - 1).toISOString(), phone: '0244000111' });
    expect((await loadTableAccess('tok-a'))?.accessToken).toBe('a');
    expect(await loadTableAccess('tok-b')).toBeNull();
    await clearTableAccess('tok-a');
    expect(await loadTableAccess('tok-a')).toBeNull();
  });
});
