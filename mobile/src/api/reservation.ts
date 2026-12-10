import { apiClient } from './client';
import type { Reservation, CreateReservationRequest, PublicReservation } from '../types/api';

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

export async function cancelReservationByCode(code: string, reason?: string): Promise<PublicReservation> {
  const { data } = await apiClient.post<PublicReservation>('/reservations/lookup/cancel', { code, reason });
  return data;
}
