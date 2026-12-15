import { apiClient } from './client';
import type { Reservation, CreateReservationRequest, PublicReservation } from '../types/api';

export type DepositPaymentStart = { paymentId: string; status: string; authorizationUrl?: string | null; message?: string | null };

export async function createReservation(req: CreateReservationRequest): Promise<Reservation> {
  const { data } = await apiClient.post<Reservation>('/reservations', req);
  return data;
}

export async function fetchMyReservations(): Promise<Reservation[]> {
  const { data } = await apiClient.get<Reservation[]>('/reservations/mine');
  return data;
}

export async function cancelReservation(id: string): Promise<void> {
  await apiClient.delete(`/reservations/${id}`);
}

/** Guests: find a booking by its reservation code (sent in the body, never the URL). */
export async function lookupReservationByCode(code: string): Promise<PublicReservation> {
  const { data } = await apiClient.post<PublicReservation>('/reservations/lookup', { code });
  return data;
}

/** Pay the deposit online with the reservation code (card opens the provider's page; MoMo prompts the phone). */
export async function payDepositByCode(
  code: string,
  method: 'MOBILE_MONEY' | 'CARD',
  momoPhone?: string,
): Promise<DepositPaymentStart> {
  const { data } = await apiClient.post<DepositPaymentStart>('/reservations/lookup/deposit/pay', {
    code,
    method,
    momoPhone: momoPhone || null,
  });
  return data;
}

/** "I've paid": checks with the provider and returns the updated booking. */
export async function verifyDepositByCode(code: string, paymentId: string): Promise<PublicReservation> {
  const { data } = await apiClient.post<PublicReservation>('/reservations/lookup/deposit/verify', { code, paymentId });
  return data;
}

export async function cancelReservationByCode(code: string, reason?: string): Promise<PublicReservation> {
  const { data } = await apiClient.post<PublicReservation>('/reservations/lookup/cancel', { code, reason });
  return data;
}
