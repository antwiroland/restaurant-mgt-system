import { apiClient } from './client';

/** The signed-in customer's cart on the server (shared with the website). version 0 = nothing saved. */
export type SavedCart<T> = { payload: T; version: number; updatedAt?: string | null };

export async function fetchSavedCart<T>(): Promise<SavedCart<T>> {
  const { data } = await apiClient.get<SavedCart<T>>('/cart');
  return data;
}

/** Rejects with HTTP 409 when another device saved since `version`. */
export async function saveCart<T>(payload: T, version: number): Promise<SavedCart<T>> {
  const { data } = await apiClient.put<SavedCart<T>>('/cart', { payload, version });
  return data;
}
