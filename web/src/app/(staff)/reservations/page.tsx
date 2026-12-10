"use client";

import Link from "next/link";
import { FormEvent, useEffect, useState } from "react";
import { useStaffSession } from "@/components/SessionProvider";
import {
  cancelReservation,
  createReservation,
  getReservationDeposit,
  getReservations,
  getTables,
  refundReservationDeposit,
  reissueReservationCode,
  takeReservationDeposit,
  updateReservationStatus,
  type DepositLedgerLine,
  type DepositView,
  type ReservationRecord,
  type ReservationStatus,
  type TableRecord,
} from "@/lib/apiClient";

const STATUSES: ReservationStatus[] = ["PENDING", "CONFIRMED", "SEATED", "COMPLETED", "NO_SHOW", "CANCELLED"];
const FILTER_STATUSES: ReservationStatus[] = ["PENDING_PAYMENT", ...STATUSES];
const CLOSED: ReservationStatus[] = ["COMPLETED", "NO_SHOW", "CANCELLED"];
const ACTIVE: ReservationStatus[] = ["PENDING_PAYMENT", "PENDING", "CONFIRMED"];

const DEPOSIT_LABEL: Record<NonNullable<ReservationRecord["depositStatus"]>, string> = {
  NONE: "No deposit",
  DUE: "Deposit due",
  PAID: "Deposit held",
  APPLIED: "Deposit used on bill",
  REFUNDED: "Deposit refunded",
  RETAINED: "Deposit kept as fee",
  PARTIALLY_REFUNDED: "Deposit partly refunded",
};

const LEDGER_LABEL: Record<DepositLedgerLine["type"], string> = {
  DEPOSIT_RECEIVED: "Received",
  DEPOSIT_APPLIED: "Taken off bill",
  DEPOSIT_REFUNDED: "Refunded",
  FEE_RETAINED: "Kept as fee",
  FEE_OUTSTANDING: "Fee owed",
  FEE_WAIVED: "Fee waived",
};

function ghs(value: number | string | null | undefined) {
  return `GHS ${Number(value ?? 0).toFixed(2)}`;
}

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

  async function onCashDeposit(reservation: ReservationRecord) {
    if (!session) return;
    if (!window.confirm(`Record ${ghs(reservation.depositRequired)} cash received for ${reservation.reference ?? "this booking"}?`)) return;
    try {
      setError("");
      await authenticatedFetch((activeSession) => takeReservationDeposit(activeSession, reservation.id, "CASH"));
      setMessage("Cash deposit recorded.");
      await loadData();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not record the deposit");
    }
  }

  async function onCancelWaived(id: string) {
    if (!session) return;
    if (!window.confirm("Cancel and refund the whole deposit with no fee?")) return;
    try {
      setError("");
      await authenticatedFetch((activeSession) => updateReservationStatus(activeSession, id, "CANCELLED", { waiveFees: true }));
      await loadData();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not cancel reservation");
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
            {FILTER_STATUSES.map((status) => <option key={status} value={status}>{status.replace("_", " ")}</option>)}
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
              {(reservation.depositRequired ?? 0) > 0 || (reservation.depositStatus && reservation.depositStatus !== "NONE") ? (
                <p className="mt-1 text-xs font-semibold text-ink">
                  {ghs(reservation.depositRequired)} · {DEPOSIT_LABEL[reservation.depositStatus ?? "NONE"]}
                  {reservation.status === "PENDING_PAYMENT" && reservation.paymentDueBy
                    ? ` · released at ${new Date(reservation.paymentDueBy).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })} if unpaid`
                    : ""}
                </p>
              ) : null}
              <div className="mt-2 flex flex-wrap gap-2">
                <select className="select text-sm" value={reservation.status} disabled={CLOSED.includes(reservation.status)} onChange={(e) => void onStatus(reservation.id, e.target.value as ReservationStatus)}>
                  {reservation.status === "PENDING_PAYMENT" ? <option value="PENDING_PAYMENT" disabled>AWAITING DEPOSIT</option> : null}
                  {STATUSES.map((status) => <option key={status} value={status}>{status.replace("_", " ")}</option>)}
                </select>
                {ACTIVE.includes(reservation.status) ? (
                  <>
                    {reservation.depositStatus === "DUE" ? (
                      <button className="btn btn-primary btn-sm" onClick={() => void onCashDeposit(reservation)}>Take cash deposit</button>
                    ) : null}
                    <button className="btn btn-danger btn-sm" title="Applies the cancellation policy to any deposit" onClick={() => void onCancel(reservation.id)}>Cancel</button>
                    {reservation.depositStatus === "PAID" ? (
                      <button className="btn btn-secondary btn-sm" title="The restaurant cancelled: refund the whole deposit, no fee" onClick={() => void onCancelWaived(reservation.id)}>Cancel, refund all</button>
                    ) : null}
                    <button className="btn btn-secondary btn-sm" title="Texts the guest a new reservation code; the old code stops working" onClick={() => void onReissue(reservation.id)}>Resend code</button>
                  </>
                ) : null}
              </div>
              {reservation.depositStatus && reservation.depositStatus !== "NONE" ? (
                <DepositDetails reservationId={reservation.id} onChanged={() => void loadData()} />
              ) : null}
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

/** Staff: the deposit ledger of one booking, and handing back what is still held on a closed booking. */
function DepositDetails({ reservationId, onChanged }: { reservationId: string; onChanged: () => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [open, setOpen] = useState(false);
  const [data, setData] = useState<{ deposit: DepositView; ledger: DepositLedgerLine[] } | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function toggle() {
    if (open) {
      setOpen(false);
      return;
    }
    setOpen(true);
    setError("");
    try {
      setData(await authenticatedFetch((s) => getReservationDeposit(s, reservationId)));
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not load the deposit");
    }
  }

  async function refund() {
    if (!data || !window.confirm(`Refund the ${ghs(data.deposit.held)} still held?`)) return;
    setBusy(true);
    setError("");
    try {
      setData(await authenticatedFetch((s) => refundReservationDeposit(s, reservationId)));
      onChanged();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not refund");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="mt-2 text-xs">
      <button type="button" className="font-semibold text-brand underline-offset-2 hover:underline" aria-expanded={open} onClick={() => void toggle()}>
        {open ? "Hide deposit" : "Deposit details"}
      </button>
      {open && data ? (
        <div className="mt-2 grid gap-2 rounded-lg bg-ivory p-3">
          <p>
            Paid {ghs(data.deposit.paid)} · Held {ghs(data.deposit.held)} · On bill {ghs(data.deposit.applied)} · Refunded {ghs(data.deposit.refunded)} · Kept {ghs(data.deposit.retained)}
            {data.deposit.outstanding > 0 ? ` · Owed ${ghs(data.deposit.outstanding)}` : ""}
          </p>
          <ul className="grid gap-1">
            {data.ledger.map((line, index) => (
              <li key={`${line.at}-${index}`} className="flex flex-wrap justify-between gap-2">
                <span>{new Date(line.at).toLocaleString()} · {LEDGER_LABEL[line.type]}{line.note ? ` · ${line.note}` : ""}</span>
                <span className="font-semibold tabular">{ghs(line.amount)}</span>
              </li>
            ))}
            {data.ledger.length === 0 ? <li className="text-ink-soft">Nothing received yet.</li> : null}
          </ul>
          {data.deposit.refundDue ? (
            <button type="button" className="btn btn-secondary btn-sm w-fit" disabled={busy} onClick={() => void refund()}>
              Refund {ghs(data.deposit.held)} held
            </button>
          ) : null}
        </div>
      ) : null}
      {error ? <p className="mt-1 text-danger">{error}</p> : null}
    </div>
  );
}
