"use client";

import { useCallback, useEffect, useState } from "react";
import { Icon } from "@/components/Icon";
import { Spinner } from "@/components/Spinner";
import {
  requestTrackVerification,
  trackOrderPublic,
  verifyTrack,
  type PublicOrderTrackView,
} from "@/lib/apiClient";
import { formatMoney } from "@/lib/brand";

const POLL_MS = 15_000;
/** Verification tokens are kept for this tab only. */
const tokenKey = (code: string) => `track-access:${code.toUpperCase().replace(/[^0-9A-Z]/g, "")}`;

export function TrackClient() {
  const [code, setCode] = useState("");
  const [active, setActive] = useState("");
  const [view, setView] = useState<PublicOrderTrackView | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);

  const refresh = useCallback(async (target: string) => {
    const token = window.sessionStorage.getItem(tokenKey(target)) ?? undefined;
    const next = await trackOrderPublic(target, token);
    if (token && !next.verified) window.sessionStorage.removeItem(tokenKey(target));
    setView(next);
  }, []);

  async function find(event: React.FormEvent) {
    event.preventDefault();
    setError("");
    if (!code.trim()) return setError("Enter your tracking code.");
    setLoading(true);
    try {
      await refresh(code.trim());
      setActive(code.trim());
    } catch (err) {
      setView(null);
      setActive("");
      setError(err instanceof Error ? err.message : "Order not found");
    } finally {
      setLoading(false);
    }
  }

  // Poll while the order is still moving.
  useEffect(() => {
    if (!active || !view || ["COMPLETED", "CANCELLED"].includes(view.progress.stage)) return;
    const timer = window.setInterval(() => void refresh(active).catch(() => undefined), POLL_MS);
    return () => window.clearInterval(timer);
  }, [active, refresh, view]);

  return (
    <section className="mx-auto grid w-full max-w-2xl gap-6">
      <form onSubmit={find} className="grid gap-3 rounded-[24px] border border-line bg-surface p-6 sm:p-8" noValidate>
        <label className="field">
          <span className="field-label">Tracking code</span>
          <div className="flex flex-col gap-2 sm:flex-row">
            <input
              className="input flex-1 font-mono uppercase tracking-wider"
              autoComplete="off"
              spellCheck={false}
              maxLength={40}
              placeholder="TRK-XXXX-XXXX"
              value={code}
              onChange={(e) => setCode(e.target.value)}
            />
            <button type="submit" className="btn btn-primary btn-md" disabled={loading}>{loading ? <Spinner /> : <Icon name="search" size={18} />} Track</button>
          </div>
        </label>
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
      </form>

      {view ? <TrackCard view={view} code={active} onVerified={() => void refresh(active)} /> : null}
    </section>
  );
}

function TrackCard({ view, code, onVerified }: { view: PublicOrderTrackView; code: string; onVerified: () => void }) {
  const cancelled = view.progress.stage === "CANCELLED";
  return (
    <article className="grid gap-6 rounded-2xl border border-line bg-surface p-6" aria-live="polite">
      <header className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <p className="kicker">{view.type === "DELIVERY" ? "Delivery" : "Pickup"} · {view.trackingCode}</p>
          <p className="mt-1 font-display text-2xl font-bold text-ink">{view.progress.label}</p>
          <p className="text-sm text-ink-soft">
            Placed {new Date(view.placedAt).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" })}
            {view.branchName ? ` · ${view.branchName}` : ""}
            {view.estimatedReadyAt && !cancelled ? ` · expected ${new Date(view.estimatedReadyAt).toLocaleTimeString(undefined, { hour: "2-digit", minute: "2-digit" })}` : ""}
          </p>
        </div>
        <span className={`badge ${view.paymentStatus === "PAID" ? "badge-success" : "badge-pending"}`}>
          {view.paymentStatus === "PAID" ? "Paid" : view.paymentStatus === "PARTIALLY_PAID" ? "Part paid" : "Not paid yet"}
        </span>
      </header>

      <ol className="grid gap-2 sm:grid-cols-[repeat(var(--n),minmax(0,1fr))]" style={{ ["--n" as string]: view.progress.steps.length }}>
        {view.progress.steps.map((step) => (
          <li key={step.stage} className="flex items-center gap-2 sm:flex-col sm:items-start" aria-current={step.state === "CURRENT" ? "step" : undefined}>
            <span className={`grid h-7 w-7 shrink-0 place-items-center rounded-full text-xs font-bold ${
              step.state === "DONE" ? (step.stage === "CANCELLED" ? "bg-danger text-white" : "bg-success text-white")
                : step.state === "CURRENT" ? (step.stage === "CANCELLED" ? "bg-danger text-white" : "bg-brand text-white") : "bg-line text-ink-muted"}`}>
              {step.state === "DONE" ? <Icon name="check" size={14} /> : step.stage === "CANCELLED" ? "×" : ""}
            </span>
            <span className={`text-sm ${step.state === "UPCOMING" ? "text-ink-muted" : "font-semibold text-ink"}`}>{step.label}</span>
          </li>
        ))}
      </ol>
      {cancelled && view.cancelReason ? <p className="alert alert-warning">Reason: {view.cancelReason}</p> : null}

      <div>
        <h2 className="font-display text-base font-bold">Your order</h2>
        <ul className="mt-2 divide-y divide-line-subtle text-sm">
          {view.items.map((item, index) => (
            <li key={`${item.name}-${index}`} className="flex justify-between gap-3 py-2">
              <span>{item.quantity} × {item.name}{item.options.length ? <span className="block text-ink-muted">{item.options.join(" · ")}</span> : null}</span>
            </li>
          ))}
        </ul>
        <dl className="mt-3 grid gap-1 text-sm">
          {Number(view.discountTotal) > 0 ? <div className="flex justify-between"><dt className="text-ink-soft">Discounts</dt><dd className="money">- {formatMoney(view.discountTotal)}</dd></div> : null}
          {Number(view.deliveryFee) > 0 ? <div className="flex justify-between"><dt className="text-ink-soft">Delivery</dt><dd className="money">{formatMoney(view.deliveryFee)}</dd></div> : null}
          <div className="flex justify-between border-t border-line pt-2 font-semibold"><dt>Total</dt><dd className="money">{formatMoney(view.total)}</dd></div>
        </dl>
      </div>

      {view.verified && view.details ? (
        <div className="grid gap-2 rounded-xl bg-ivory p-4 text-sm">
          {view.details.customerName ? <p><span className="text-ink-soft">For</span> <span className="font-semibold">{view.details.customerName}</span></p> : null}
          {view.details.deliveryAddress ? <p><span className="text-ink-soft">Deliver to</span> <span className="font-semibold">{view.details.deliveryAddress}</span></p> : null}
          {view.details.pickupCode && view.type === "PICKUP" && !cancelled ? (
            <p><span className="text-ink-soft">Show this at the counter</span> <span className="ml-1 font-mono text-xl font-bold tracking-[0.2em]">{view.details.pickupCode}</span></p>
          ) : null}
          {view.details.riderLocationAt ? <p className="text-ink-soft">Rider last seen {new Date(view.details.riderLocationAt).toLocaleTimeString()}</p> : null}
        </div>
      ) : view.verificationPhoneMasked && !cancelled ? (
        <VerifyPanel code={code} phoneMasked={view.verificationPhoneMasked} onVerified={onVerified} />
      ) : null}
    </article>
  );
}

function VerifyPanel({ code, phoneMasked, onVerified }: { code: string; phoneMasked: string; onVerified: () => void }) {
  const [sent, setSent] = useState(false);
  const [otp, setOtp] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function send() {
    setBusy(true);
    setError("");
    try {
      await requestTrackVerification(code);
      setSent(true);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not send the code");
    } finally {
      setBusy(false);
    }
  }

  async function verify(event: React.FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError("");
    try {
      const grant = await verifyTrack(code, otp.trim());
      window.sessionStorage.setItem(tokenKey(code), grant.accessToken);
      onVerified();
    } catch (err) {
      setError(err instanceof Error ? err.message : "That code did not work");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="rounded-xl border border-dashed border-line-strong p-4 text-sm">
      <p className="font-semibold text-ink">Delivery address and pickup code are hidden</p>
      <p className="mt-1 text-ink-soft">We can text a code to the number on the order ({phoneMasked}) to show them.</p>
      {!sent ? (
        <button type="button" className="btn btn-secondary btn-sm mt-3" onClick={() => void send()} disabled={busy}>{busy ? <Spinner /> : null} Text me a code</button>
      ) : (
        <form className="mt-3 flex flex-col gap-2 sm:flex-row" onSubmit={verify}>
          <input className="input tabular tracking-[0.3em] sm:max-w-40" inputMode="numeric" autoComplete="one-time-code" maxLength={8} value={otp} onChange={(e) => setOtp(e.target.value.replace(/\D/g, ""))} aria-label="Code from SMS" autoFocus />
          <button type="submit" className="btn btn-primary btn-sm" disabled={busy || otp.length < 4}>{busy ? <Spinner /> : null} Show details</button>
        </form>
      )}
      {error ? <p className="mt-2 text-danger-on" role="alert">{error}</p> : null}
    </div>
  );
}
