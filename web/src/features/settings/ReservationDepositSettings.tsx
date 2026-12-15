"use client";

import { useEffect, useState } from "react";
import { useStaffSession } from "@/components/SessionProvider";
import { Spinner } from "@/components/Spinner";
import {
  getDepositReport,
  getReservationPaymentSettings,
  saveReservationPaymentSettings,
  type BranchRecord,
  type DepositFeeType,
  type DepositReport,
  type ReservationPaymentSettings,
} from "@/lib/apiClient";
import { formatMoney } from "@/lib/brand";

const FEE_LABEL: Record<DepositFeeType, string> = {
  NONE: "No fee",
  FIXED: "Fixed amount (GHS)",
  PERCENT_OF_DEPOSIT: "% of the deposit",
};

function isoDay(offsetDays: number): string {
  const d = new Date();
  d.setDate(d.getDate() + offsetDays);
  return d.toISOString().slice(0, 10);
}

/**
 * Reservation deposit and cancellation policy: the default for every branch, or a branch's own override.
 * The server validates and applies it; nothing here is used to work out money.
 */
export function ReservationDepositSettings({ branches }: { branches: BranchRecord[] }) {
  const { authenticatedFetch } = useStaffSession();
  const [branchId, setBranchId] = useState("");
  const [settings, setSettings] = useState<ReservationPaymentSettings | null>(null);
  const [policy, setPolicy] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [saved, setSaved] = useState("");
  const [from, setFrom] = useState(isoDay(-30));
  const [to, setTo] = useState(isoDay(0));
  const [report, setReport] = useState<DepositReport | null>(null);

  useEffect(() => {
    let active = true;
    authenticatedFetch((s) => getReservationPaymentSettings(s, branchId || null))
      .then((record) => {
        if (!active) return;
        setSettings(record.settings);
        setPolicy(record.policy);
        setError("");
      })
      .catch((err) => {
        if (active) setError(err instanceof Error ? err.message : "Could not load deposit settings");
      });
    return () => {
      active = false;
    };
  }, [authenticatedFetch, branchId]);

  function update<K extends keyof ReservationPaymentSettings>(key: K, value: ReservationPaymentSettings[K]) {
    setSaved("");
    setSettings((current) => (current ? { ...current, [key]: value } : current));
  }

  async function save(event: React.FormEvent) {
    event.preventDefault();
    if (!settings) return;
    setBusy(true);
    setError("");
    setSaved("");
    try {
      const record = await authenticatedFetch((s) => saveReservationPaymentSettings(s, settings, branchId || null));
      setSettings(record.settings);
      setPolicy(record.policy);
      setSaved(branchId ? "Saved for this branch." : "Saved as the default for all branches.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not save");
    } finally {
      setBusy(false);
    }
  }

  async function runReport() {
    setBusy(true);
    setError("");
    try {
      const start = new Date(`${from}T00:00:00`);
      const end = new Date(`${to}T00:00:00`);
      end.setDate(end.getDate() + 1);
      setReport(await authenticatedFetch((s) => getDepositReport(s, start.toISOString(), end.toISOString())));
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not load the report");
    } finally {
      setBusy(false);
    }
  }

  const number = (value: string) => (value === "" ? 0 : Number(value));

  return (
    <section className="panel grid gap-4">
      <div>
        <p className="kicker">Reservations</p>
        <h2 className="font-display text-lg font-bold text-ink">Deposits and cancellation fees</h2>
      </div>
      <label className="field max-w-sm">
        <span className="field-label">Applies to</span>
        <select className="select" value={branchId} onChange={(e) => setBranchId(e.target.value)}>
          <option value="">All branches (default)</option>
          {branches.map((b) => (
            <option key={b.id} value={b.id}>{b.name}</option>
          ))}
        </select>
        {branchId ? <span className="field-hint">Until saved, this branch uses the default.</span> : null}
      </label>

      {settings ? (
        <form onSubmit={save} className="grid gap-4" noValidate>
          <div className="grid gap-3 md:grid-cols-3">
            <label className="field">
              <span className="field-label">Deposit</span>
              <select className="select" value={settings.paymentMode} onChange={(e) => update("paymentMode", e.target.value as ReservationPaymentSettings["paymentMode"])}>
                <option value="NONE">Off</option>
                <option value="OPTIONAL">Optional</option>
                <option value="REQUIRED">Required to confirm</option>
              </select>
            </label>
            <label className="field">
              <span className="field-label">Amount (GHS)</span>
              <input className="input" type="number" min={0} step="0.01" value={settings.depositAmount} disabled={settings.paymentMode === "NONE"}
                onChange={(e) => update("depositAmount", number(e.target.value))} />
            </label>
            <label className="field">
              <span className="field-label">Charged</span>
              <select className="select" value={settings.depositType} disabled={settings.paymentMode === "NONE"}
                onChange={(e) => update("depositType", e.target.value as ReservationPaymentSettings["depositType"])}>
                <option value="FIXED">Per booking</option>
                <option value="PER_GUEST">Per guest</option>
              </select>
            </label>
            <label className="field">
              <span className="field-label">Only for parties of at least</span>
              <input className="input" type="number" min={1} max={100} value={settings.minPartySize}
                onChange={(e) => update("minPartySize", number(e.target.value))} />
            </label>
            <label className="field">
              <span className="field-label">Minutes to pay before release</span>
              <input className="input" type="number" min={5} max={1440} value={settings.paymentHoldMins}
                onChange={(e) => update("paymentHoldMins", number(e.target.value))} />
            </label>
            <label className="flex items-center gap-2 self-end pb-2 text-sm">
              <input type="checkbox" checked={settings.depositDeductible} onChange={(e) => update("depositDeductible", e.target.checked)} />
              Take the deposit off the bill
            </label>
          </div>

          <div className="grid gap-3 md:grid-cols-3">
            <label className="field">
              <span className="field-label">Free cancellation up to (hours before)</span>
              <input className="input" type="number" min={0} max={720} step="0.5" value={settings.freeCancelWindowMins / 60}
                onChange={(e) => update("freeCancelWindowMins", Math.round(number(e.target.value) * 60))} />
            </label>
            <label className="flex items-center gap-2 self-end pb-2 text-sm">
              <input type="checkbox" checked={settings.refundWithinWindow} onChange={(e) => update("refundWithinWindow", e.target.checked)} />
              Refund the deposit when cancelled in time
            </label>
            <label className="field">
              <span className="field-label">Fee above the deposit</span>
              <select className="select" value={settings.shortfallPolicy}
                onChange={(e) => update("shortfallPolicy", e.target.value as ReservationPaymentSettings["shortfallPolicy"])}>
                <option value="WAIVE">Waive the difference</option>
                <option value="RECORD_OUTSTANDING">Record it as owed</option>
              </select>
            </label>
            <FeeFields label="Late cancellation" type={settings.lateCancelFeeType} value={settings.lateCancelFeeValue}
              onType={(t) => update("lateCancelFeeType", t)} onValue={(v) => update("lateCancelFeeValue", v)} />
            <FeeFields label="No-show" type={settings.noShowFeeType} value={settings.noShowFeeValue}
              onType={(t) => update("noShowFeeType", t)} onValue={(v) => update("noShowFeeValue", v)} />
          </div>

          {policy ? <p className="rounded-xl bg-ivory p-3 text-sm text-ink-soft">Guests see: {policy}</p> : null}
          <div className="flex items-center justify-end gap-3">
            {saved ? <span className="text-sm text-success" role="status">{saved}</span> : null}
            <button className="btn btn-primary" disabled={busy}>{busy ? <Spinner /> : null} Save policy</button>
          </div>
        </form>
      ) : null}

      <div className="grid gap-3 rounded-2xl border border-line p-4">
        <h3 className="font-display font-bold text-ink">Deposit report</h3>
        <div className="flex flex-wrap items-end gap-2">
          <label className="field"><span className="field-label">From</span><input className="input" type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
          <label className="field"><span className="field-label">To</span><input className="input" type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
          <button type="button" className="btn btn-secondary" disabled={busy} onClick={() => void runReport()}>Show</button>
        </div>
        {report ? (
          <dl className="grid grid-cols-2 gap-3 text-sm md:grid-cols-4">
            <div><dt className="kicker">Received</dt><dd className="font-semibold">{formatMoney(report.received)} ({report.depositsReceived})</dd></div>
            <div><dt className="kicker">Taken off bills</dt><dd className="font-semibold">{formatMoney(report.applied)}</dd></div>
            <div><dt className="kicker">Refunded</dt><dd className="font-semibold">{formatMoney(report.refunded)}</dd></div>
            <div><dt className="kicker">Kept as fees</dt><dd className="font-semibold">{formatMoney(report.retained)}</dd></div>
            <div><dt className="kicker">Fees owed</dt><dd className="font-semibold">{formatMoney(report.outstanding)}</dd></div>
            <div><dt className="kicker">Fees waived</dt><dd className="font-semibold">{formatMoney(report.waived)}</dd></div>
          </dl>
        ) : null}
      </div>
      {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
    </section>
  );
}

function FeeFields({
  label,
  type,
  value,
  onType,
  onValue,
}: {
  label: string;
  type: DepositFeeType;
  value: number;
  onType: (type: DepositFeeType) => void;
  onValue: (value: number) => void;
}) {
  return (
    <div className="field">
      <span className="field-label">{label} fee</span>
      <div className="flex gap-2">
        <select className="select" value={type} onChange={(e) => onType(e.target.value as DepositFeeType)} aria-label={`${label} fee type`}>
          {(Object.keys(FEE_LABEL) as DepositFeeType[]).map((t) => (
            <option key={t} value={t}>{FEE_LABEL[t]}</option>
          ))}
        </select>
        <input className="input w-28" type="number" min={0} max={type === "PERCENT_OF_DEPOSIT" ? 100 : undefined} step="0.01"
          value={value} disabled={type === "NONE"} aria-label={`${label} fee value`}
          onChange={(e) => onValue(e.target.value === "" ? 0 : Number(e.target.value))} />
      </div>
    </div>
  );
}
