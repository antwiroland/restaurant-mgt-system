"use client";

import { useState } from "react";
import {
  payDepositByCode,
  verifyDepositByCode,
  type CancellationQuote,
  type DepositView,
  type PublicReservationView,
} from "@/lib/apiClient";
import { Icon } from "@/components/Icon";
import { Spinner } from "@/components/Spinner";

export function ghs(value: number | string | null | undefined) {
  return `GHS ${Number(value ?? 0).toFixed(2)}`;
}

function formatTime(iso: string) {
  return new Date(iso).toLocaleTimeString(undefined, { hour: "2-digit", minute: "2-digit" });
}

const DEPOSIT_LABEL: Record<DepositView["status"], string> = {
  NONE: "No deposit",
  DUE: "Deposit due",
  PAID: "Deposit paid",
  APPLIED: "Taken off your bill",
  REFUNDED: "Refunded",
  RETAINED: "Kept as a fee",
  PARTIALLY_REFUNDED: "Partly refunded",
};

/** Plain-language result of cancelling now, for the confirmation dialog. */
export function describeCancellation(quote: CancellationQuote | null | undefined): string | null {
  if (!quote) return null;
  const parts: string[] = [];
  if (quote.refund > 0) parts.push(`${ghs(quote.refund)} of your deposit will be refunded`);
  if (quote.kept > 0) parts.push(`${ghs(quote.kept)} will be kept as a ${quote.free ? "non-refundable deposit" : "late cancellation fee"}`);
  if (quote.owed > 0) parts.push(`${ghs(quote.owed)} will be recorded as owed`);
  if (parts.length === 0) return quote.free ? "Cancelling now is free of charge." : null;
  return `${parts.join(", ")}.`;
}

/**
 * The deposit on the guest's booking: what is due or held, the booking policy, and paying online with the code.
 * Amounts all come from the server.
 */
export function DepositPanel({
  code,
  booking,
  onUpdated,
}: {
  code: string;
  booking: PublicReservationView;
  onUpdated: (next: PublicReservationView) => void;
}) {
  const deposit = booking.deposit;
  const [method, setMethod] = useState<"MOBILE_MONEY" | "CARD">("MOBILE_MONEY");
  const [phone, setPhone] = useState("");
  const [paying, setPaying] = useState(false);
  const [checking, setChecking] = useState(false);
  const [paymentId, setPaymentId] = useState<string | null>(null);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");

  if (!deposit || (deposit.status === "NONE" && !deposit.policy)) return null;

  const canPay = deposit.status === "DUE" && booking.cancellable;

  async function pay(event: React.FormEvent) {
    event.preventDefault();
    setError("");
    setMessage("");
    if (method === "MOBILE_MONEY" && !/^\+?[0-9\s-]{7,20}$/.test(phone.trim())) {
      setError("Enter the Mobile Money number to charge");
      return;
    }
    setPaying(true);
    try {
      const started = await payDepositByCode(code, method, method === "MOBILE_MONEY" ? phone.replace(/\s+/g, "") : undefined);
      setPaymentId(started.paymentId);
      if (method === "CARD" && started.authorizationUrl) {
        window.location.assign(started.authorizationUrl);
        return;
      }
      setMessage(started.message || "Approve the payment prompt on your phone, then tap “I've paid”.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "We couldn't start the payment");
    } finally {
      setPaying(false);
    }
  }

  async function check() {
    if (!paymentId) return;
    setChecking(true);
    setError("");
    try {
      const next = await verifyDepositByCode(code, paymentId);
      onUpdated(next);
      if (next.deposit?.status === "DUE") {
        setMessage("We haven't received the payment yet. If you approved it, give it a minute and check again.");
      } else {
        setMessage("");
        setPaymentId(null);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "We couldn't check the payment");
    } finally {
      setChecking(false);
    }
  }

  return (
    <section className="grid gap-3 rounded-xl border border-line bg-ivory p-4 text-sm" aria-label="Deposit">
      {deposit.required > 0 ? (
        <div className="flex flex-wrap items-baseline justify-between gap-2">
          <p className="kicker">Deposit</p>
          <p className="font-semibold text-ink">
            {ghs(deposit.required)} · {DEPOSIT_LABEL[deposit.status]}
          </p>
        </div>
      ) : null}
      {booking.status === "PENDING_PAYMENT" && deposit.payBy ? (
        <p className="alert alert-warning" role="status">
          <Icon name="alert" size={18} className="mt-0.5 shrink-0" />
          Pay the deposit by {formatTime(deposit.payBy)} to keep this table. Unpaid bookings are released.
        </p>
      ) : null}
      {deposit.refunded > 0 || deposit.retained > 0 || deposit.applied > 0 ? (
        <dl className="grid grid-cols-3 gap-2">
          <div><dt className="kicker">Off your bill</dt><dd className="font-semibold text-ink">{ghs(deposit.applied)}</dd></div>
          <div><dt className="kicker">Refunded</dt><dd className="font-semibold text-ink">{ghs(deposit.refunded)}</dd></div>
          <div><dt className="kicker">Kept</dt><dd className="font-semibold text-ink">{ghs(deposit.retained)}</dd></div>
        </dl>
      ) : null}
      {deposit.refundDue ? (
        <p className="text-ink-soft">The rest of your deposit can be collected at the restaurant.</p>
      ) : null}
      {deposit.policy ? <p className="text-ink-soft">{deposit.policy}</p> : null}

      {canPay ? (
        <form onSubmit={pay} className="grid gap-3 border-t border-line pt-3" noValidate>
          <div className="segmented w-fit" role="radiogroup" aria-label="Pay with">
            <button type="button" role="radio" aria-checked={method === "MOBILE_MONEY"} onClick={() => setMethod("MOBILE_MONEY")}>Mobile Money</button>
            <button type="button" role="radio" aria-checked={method === "CARD"} onClick={() => setMethod("CARD")}>Card</button>
          </div>
          {method === "MOBILE_MONEY" ? (
            <label className="field">
              <span className="field-label">Mobile Money number</span>
              <input className="input" type="tel" inputMode="tel" autoComplete="tel" placeholder="+233 20 000 0000" value={phone} onChange={(e) => setPhone(e.target.value)} />
            </label>
          ) : null}
          <div className="flex flex-wrap justify-end gap-2">
            {paymentId ? (
              <button type="button" className="btn btn-secondary" onClick={() => void check()} disabled={checking}>
                {checking ? <Spinner /> : null} I&apos;ve paid
              </button>
            ) : null}
            <button type="submit" className="btn btn-primary" disabled={paying}>
              {paying ? <Spinner /> : null} Pay {ghs(deposit.required)}
            </button>
          </div>
        </form>
      ) : null}
      {message ? <p className="alert alert-info" role="status">{message}</p> : null}
      {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
    </section>
  );
}
