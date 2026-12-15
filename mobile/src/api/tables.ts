import AsyncStorage from '@react-native-async-storage/async-storage';
import { apiClient } from './client';
import type { TableAccessGrant, TableScanResult } from '../types/api';
import { saveTableAccess } from '../tableAccess';

const SESSION_KEY = 'tableSessionId';

export async function scanQrToken(qrToken: string): Promise<TableScanResult> {
  const { data } = await apiClient.post<TableScanResult>('/tables/scan', { qrToken });
  return data;
}

async function deviceSessionId(): Promise<string> {
  const existing = await AsyncStorage.getItem(SESSION_KEY);
  if (existing) return existing;
  const created = `app-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
  await AsyncStorage.setItem(SESSION_KEY, created);
  return created;
}

/**
 * Enters the guest's phone number for a scanned table. On success the access token is kept on the device for the
 * table's pages. A number that does not match an occupied table fails with 403 and the generic "Table Occupied" message.
 */
export async function verifyTableAccess(tableToken: string, phone: string): Promise<TableAccessGrant> {
  const { data } = await apiClient.post<TableAccessGrant>(`/tables/public/${encodeURIComponent(tableToken)}/access`, { phone });
  await saveTableAccess(tableToken, { accessToken: data.accessToken, expiresAt: data.expiresAt, phone });
  return data;
}

/** Registers this device as ordering at the scanned table so staff can see active guest sessions. */
export async function linkTableSession(tableToken: string): Promise<void> {
  const sessionId = await deviceSessionId();
  await apiClient.post('/qr/sessions/link', { tableToken, sessionId });
}
