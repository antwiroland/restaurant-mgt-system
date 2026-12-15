"use client";

import { useState } from "react";
import { useStaffSession } from "@/components/SessionProvider";
import { Spinner } from "@/components/Spinner";
import { getPromoReport, type PromoReport } from "@/lib/apiClient";
import { formatMoney } from "@/lib/brand";

function isoDay(offsetDays: number): string {
  const d = new Date();
  d.setDate(d.getDate() + offsetDays);
  return d.toISOString().slice(0, 10);
}

/** Uses and money given away per promo code over a date range (redemptions; cancelled orders are reversed). */
export function PromoReportPanel() {
  const { authenticatedFetch } = useStaffSession();
  const [from, setFrom] = useState(isoDay(-30));
  const [to, setTo] = useState(isoDay(0));
  const [report, setReport] = useState<PromoReport | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function run() {
    setBusy(true);
    setError("");
    try {
      const start = new Date(`${from}T00:00:00`);
      const end = new Date(`${to}T00:00:00`);
      end.setDate(end.getDate() + 1); // the end day is included
      setReport(await authenticatedFetch((s) => getPromoReport(s, start.toISOString(), end.toISOString())));
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not load the report");
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="mt-6 rounded-2xl border border-line p-4">
      <div className="flex flex-wrap items-end gap-3">
        <div className="mr-auto">
          <p className="kicker">Report</p>
          <h3 className="text-lg font-semibold">Promo code usage</h3>
        </div>
        <label className="grid gap-1 text-sm text-ink-soft">
          <span>From</span>
          <input className="input" type="date" value={from} max={to} onChange={(e) => setFrom(e.target.value)} />
        </label>
        <label className="grid gap-1 text-sm text-ink-soft">
          <span>To</span>
          <input className="input" type="date" value={to} min={from} onChange={(e) => setTo(e.target.value)} />
        </label>
        <button className="btn btn-sm" onClick={() => void run()} disabled={busy}>{busy ? <Spinner /> : null} Show</button>
      </div>
      {error ? <p className="alert alert-danger mt-3">{error}</p> : null}
      {report ? (
        report.codes.length === 0 ? (
          <p className="mt-3 text-sm text-ink-soft">No promo codes were used in this period.</p>
        ) : (
          <div className="mt-3 overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="text-left text-ink-soft">
                <tr>
                  <th className="py-2 pr-3">Code</th>
                  <th className="py-2 pr-3 text-right">Orders</th>
                  <th className="py-2 pr-3 text-right">Cancelled</th>
                  <th className="py-2 pr-3 text-right">Discount</th>
                  <th className="py-2 text-right">Delivery waived</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-line-subtle">
                {report.codes.map((row) => (
                  <tr key={row.promoCodeId}>
                    <td className="py-2 pr-3 font-mono font-semibold">{row.code}</td>
                    <td className="py-2 pr-3 text-right tabular">{row.uses}</td>
                    <td className="py-2 pr-3 text-right tabular text-ink-muted">{row.reversed}</td>
                    <td className="py-2 pr-3 text-right money">{formatMoney(row.discountTotal)}</td>
                    <td className="py-2 text-right money">{formatMoney(row.deliveryFeeWaived)}</td>
                  </tr>
                ))}
              </tbody>
              <tfoot className="font-semibold">
                <tr className="border-t border-line">
                  <td className="py-2 pr-3">Total</td>
                  <td className="py-2 pr-3 text-right tabular">{report.totalUses}</td>
                  <td />
                  <td className="py-2 pr-3 text-right money">{formatMoney(report.totalDiscount)}</td>
                  <td className="py-2 text-right money">{formatMoney(report.totalDeliveryFeeWaived)}</td>
                </tr>
              </tfoot>
            </table>
          </div>
        )
      ) : null}
    </section>
  );
}
