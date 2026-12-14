"use client";

import { useEffect, useRef, useState } from "react";
import { useStaffSession } from "@/components/SessionProvider";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, ErrorState } from "@/components/ui";
import { getKitchenReceipts, type KitchenReceipt } from "@/lib/kitchenApi";

const PERIODS = [
  { days: 7, label: "Last 7 days" },
  { days: 30, label: "Last 30 days" },
  { days: 90, label: "Last 90 days" },
];

function qty(value: string | number): string {
  return Number(Number(value).toFixed(3)).toString();
}

/**
 * What arrived in the kitchen: deliveries recorded here and supplies signed for on store waybills, with who received
 * them and the waybill number, so the kitchen can answer for its stock.
 */
export function KitchenReceiptsPanel({ branchId }: { branchId?: string }) {
  const { authenticatedFetch } = useStaffSession();
  // A token refresh changes authenticatedFetch; that must not reload the list and drop unsaved changes.
  const fetchRef = useRef(authenticatedFetch);
  useEffect(() => {
    fetchRef.current = authenticatedFetch;
  });
  const [days, setDays] = useState(30);
  const [rows, setRows] = useState<KitchenReceipt[] | null>(null);
  const [error, setError] = useState("");
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let live = true;
    const from = new Date(Date.now() - days * 86_400_000).toISOString();
    fetchRef.current((s) => getKitchenReceipts(s, { branchId, from }))
      .then((next) => { if (live) { setRows(next); setError(""); } })
      .catch((err) => { if (live) { setRows([]); setError(err instanceof Error ? err.message : "Could not load kitchen receipts"); } });
    return () => { live = false; };
  }, [branchId, days, attempt]);

  return (
    <section className="panel grid gap-3" aria-labelledby="kitchen-receipts-title">
      <div className="flex flex-wrap items-end justify-between gap-2">
        <div>
          <h2 id="kitchen-receipts-title" className="heading-md">Kitchen receipts</h2>
          <p className="text-sm text-ink-soft">Stock received into the kitchen: deliveries and store waybills signed by kitchen staff.</p>
        </div>
        <label className="grid gap-1 text-sm">
          <span className="text-ink-soft">Period</span>
          <select className="select w-auto" value={days} onChange={(e) => { setRows(null); setDays(Number(e.target.value)); }}>
            {PERIODS.map((p) => <option key={p.days} value={p.days}>{p.label}</option>)}
          </select>
        </label>
      </div>

      {error ? <ErrorState message={error} onRetry={() => { setRows(null); setAttempt((n) => n + 1); }} /> : null}
      {rows === null ? (
        <div className="grid gap-2" aria-busy="true">{[0, 1, 2].map((i) => <Skeleton key={i} className="h-10 w-full" />)}</div>
      ) : rows.length === 0 && !error ? (
        <EmptyState compact icon="box" title="Nothing received in this period" description="Restocks and signed store waybills appear here." />
      ) : rows.length > 0 ? (
        <div className="max-h-[28rem] overflow-auto rounded-lg border border-line">
          <table className="w-full min-w-[640px] text-sm">
            <thead className="sticky top-0 bg-surface text-left text-ink-soft">
              <tr>
                <th className="px-3 py-2 font-medium">Received</th>
                <th className="px-3 py-2 font-medium">Ingredient</th>
                <th className="px-3 py-2 text-right font-medium">Quantity</th>
                <th className="px-3 py-2 font-medium">Source</th>
                <th className="px-3 py-2 font-medium">Branch</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-line">
              {rows.map((r) => (
                <tr key={r.movement.id}>
                  <td className="whitespace-nowrap px-3 py-2">{new Date(r.movement.createdAt).toLocaleString()}</td>
                  <td className="px-3 py-2 font-medium">{r.ingredientName}</td>
                  <td className="px-3 py-2 text-right tabular">{qty(r.movement.changeQuantity)} {r.unit ?? ""}</td>
                  <td className="px-3 py-2">
                    {r.movement.reason === "FROM_STORE"
                      ? <span className="badge badge-info">Waybill {r.movement.referenceNo}</span>
                      : <span className="badge badge-neutral">Delivery{r.movement.supplier ? ` · ${r.movement.supplier}` : ""}</span>}
                  </td>
                  <td className="px-3 py-2 text-ink-soft">{r.movement.branchName ?? "—"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : null}
    </section>
  );
}
