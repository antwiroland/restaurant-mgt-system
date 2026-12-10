"use client";

import Link from "next/link";
import { FormEvent, useEffect, useState } from "react";
import { useStaffSession } from "@/components/SessionProvider";
import {
  cancelReservation,
  createReservation,
  getReservations,
  getTables,
  reissueReservationCode,
  updateReservationStatus,
  type ReservationRecord,
  type ReservationStatus,
  type TableRecord,
} from "@/lib/apiClient";

const STATUSES: ReservationStatus[] = ["PENDING", "CONFIRMED", "SEATED", "COMPLETED", "NO_SHOW", "CANCELLED"];
const CLOSED: ReservationStatus[] = ["COMPLETED", "NO_SHOW", "CANCELLED"];

export default function ReservationsPage() {
  const { session, loading, authenticatedFetch } = useStaffSession();
  const [tables, setTables] = useState<TableRecord[]>([]);
  const [reservations, setReservations] = useState<ReservationRecord[]>([]);
  const [query, setQuery] = useState("");
  const [statusFilter, setStatusFilter] = useState<ReservationStatus | "ALL">("ALL");
  const [error, setError] = useState("");
  const [message, setMessage] = useState("");

  const [filterDate, setFilterDate] = useState("");
  const [filterTableId, setFilterTableId] = useState("");

  const [form, setForm] = useState({
    tableId: "",
    customerName: "",
    customerPhone: "",
    partySize: "2",
    reservedAt: "",
    durationMins: "60",
    notes: "",
  });
  const filteredReservations = reservations.filter((reservation) => {
    const normalizedQuery = query.trim().toLowerCase();
    const matchesQuery = !normalizedQuery
      || reservation.tableNumber.toLowerCase().includes(normalizedQuery)
      || (reservation.customerName?.toLowerCase().includes(normalizedQuery) ?? false)
      || (reservation.customerPhone?.toLowerCase().includes(normalizedQuery) ?? false);
    const matchesStatus = statusFilter === "ALL" || reservation.status === statusFilter;
    return matchesQuery && matchesStatus;
  });

  async function loadData() {
    if (!session) return;
    const [t, r] = await authenticatedFetch(async (activeSession) => {
      const [tablesRes, reservationsRes] = await Promise.all([
        getTables(activeSession),
        getReservations(activeSession, {
          date: filterDate || undefined,
          tableId: filterTableId || undefined,
        }),
      ]);
      return [tablesRes, reservationsRes] as const;
    });
    setTables(t);
    setReservations(r);
    if (!form.tableId && t.length > 0) {
      setForm((current) => ({ ...current, tableId: t[0].id }));
    }
  }

  useEffect(() => {
    loadData().catch((err) => setError(err instanceof Error ? err.message : "Could not load reservations"));
  }, [session, filterDate, filterTableId]);

  async function onCreate(event: FormEvent) {
    event.preventDefault();
    if (!session) return;
    try {
      setError("");
      await authenticatedFetch((activeSession) =>
        createReservation(activeSession, {
          tableId: form.tableId,
          customerName: form.customerName || undefined,
          customerPhone: form.customerPhone || undefined,
          partySize: Number.parseInt(form.partySize || "1", 10),
          reservedAt: new Date(form.reservedAt).toISOString(),
          durationMins: Number.parseInt(form.durationMins || "60", 10),
          notes: form.notes || undefined,
        }),
      );
      setMessage("Reservation created");
      await loadData();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not create reservation");
    }
  }

  async function onStatus(id: string, status: ReservationStatus) {
    if (!session) return;
    try {
      setError("");
      await authenticatedFetch((activeSession) => updateReservationStatus(activeSession, id, status));
      await loadData();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not update reservation status");
    }
  }

  async function onReissue(id: string) {
    if (!session) return;
    try {
      setError("");
      await authenticatedFetch((activeSession) => reissueReservationCode(activeSession, id));
      setMessage("A new reservation code was texted to the guest. Their previous code no longer works.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not resend the code");
    }
  }

  async function onCancel(id: string) {
    if (!session) return;
    try {
      setError("");
      await authenticatedFetch((activeSession) => cancelReservation(activeSession, id));
      await loadData();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not cancel reservation");
    }
  }

  if (loading) return <main className="shell"><section className="panel">Loading reservations...</section></main>;
  if (!session) return <main className="shell"><section className="panel"><p className="kicker">Reservations</p><h1 className="heading-lg mt-1">Staff access required</h1><Link href="/login" className="mt-4 inline-flex btn btn-primary">Open Login</Link></section></main>;

  return (
    <main className="shell grid gap-4">
      <section className="panel">
        <p className="kicker">Reservations</p>
        <h1 className="heading-lg mt-1">Reservation Management</h1>
        <div className="mt-3 flex flex-wrap gap-2">
          <input className="input" type="date" value={filterDate} onChange={(e) => setFilterDate(e.target.value)} />
          <select className="select" value={filterTableId} onChange={(e) => setFilterTableId(e.target.value)}>
            <option value="">All tables</option>
            {tables.map((table) => <option key={table.id} value={table.id}>Table {table.number}</option>)}
          </select>
          <input className="input" placeholder="Search guest, phone, or table" value={query} onChange={(e) => setQuery(e.target.value)} />
          <select className="select" value={statusFilter} onChange={(e) => setStatusFilter(e.target.value as ReservationStatus | "ALL")}>
            <option value="ALL">All statuses</option>
            {STATUSES.map((status) => <option key={status} value={status}>{status.replace("_", " ")}</option>)}
          </select>
        </div>
      </section>

      <section className="panel">
        <h2 className="font-display text-lg font-bold text-ink">Create Reservation</h2>
        <form className="mt-3 grid gap-2 md:grid-cols-3" onSubmit={(event) => void onCreate(event)}>
          <select className="select" value={form.tableId} onChange={(e) => setForm((s) => ({ ...s, tableId: e.target.value }))} required>
            <option value="">Select table</option>
            {tables.map((table) => <option key={table.id} value={table.id}>Table {table.number}</option>)}
          </select>
          <input className="input" placeholder="Customer name" value={form.customerName} onChange={(e) => setForm((s) => ({ ...s, customerName: e.target.value }))} />
          <input className="input" inputMode="tel" placeholder="Customer phone" value={form.customerPhone} onChange={(e) => setForm((s) => ({ ...s, customerPhone: e.target.value }))} />
          <input className="input" placeholder="Party size" type="number" min={1} value={form.partySize} onChange={(e) => setForm((s) => ({ ...s, partySize: e.target.value }))} required />
          <input className="input" type="datetime-local" value={form.reservedAt} onChange={(e) => setForm((s) => ({ ...s, reservedAt: e.target.value }))} required />
          <input className="input" placeholder="Duration mins" type="number" min={15} value={form.durationMins} onChange={(e) => setForm((s) => ({ ...s, durationMins: e.target.value }))} />
          <input className="md:col-span-2 input" placeholder="Notes" value={form.notes} onChange={(e) => setForm((s) => ({ ...s, notes: e.target.value }))} />
          <button className="btn btn-primary">Create</button>
        </form>
      </section>

      <section className="panel">
        <h2 className="font-display text-lg font-bold text-ink">Existing Reservations</h2>
        <ul className="mt-3 grid gap-2">
          {filteredReservations.map((reservation) => (
            <li key={reservation.id} className="rounded-xl border border-line bg-surface p-3">
              <p className="font-semibold">Table {reservation.tableNumber} · {reservation.customerName || "Guest"} ({reservation.partySize}){reservation.reference ? <span className="ml-2 font-mono text-xs text-ink-muted">{reservation.reference}</span> : null}</p>
              <p className="text-xs text-ink-soft">{new Date(reservation.reservedAt).toLocaleString()} · {reservation.durationMins} mins · {reservation.customerPhone || "No phone"}</p>
              <div className="mt-2 flex flex-wrap gap-2">
                <select className="select text-sm" value={reservation.status} disabled={CLOSED.includes(reservation.status)} onChange={(e) => void onStatus(reservation.id, e.target.value as ReservationStatus)}>
                  {STATUSES.map((status) => <option key={status} value={status}>{status.replace("_", " ")}</option>)}
                </select>
                {reservation.status === "PENDING" || reservation.status === "CONFIRMED" ? (
                  <>
                    <button className="btn btn-danger btn-sm" onClick={() => void onCancel(reservation.id)}>Cancel</button>
                    <button className="btn btn-secondary btn-sm" title="Texts the guest a new reservation code; the old code stops working" onClick={() => void onReissue(reservation.id)}>Resend code</button>
                  </>
                ) : null}
              </div>
            </li>
          ))}
          {filteredReservations.length === 0 ? <li className="rounded-xl border border-dashed border-line p-3 text-sm text-ink-soft">No reservations match the current filters.</li> : null}
        </ul>
        {error ? <p className="mt-3 alert alert-danger">{error}</p> : null}
        {message ? <p className="mt-3 alert alert-success">{message}</p> : null}
      </section>
    </main>
  );
}


