"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { Icon } from "@/components/Icon";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, ErrorState, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { useHrAccess } from "@/features/hr/HrAccessContext";
import { errorMessage, formatDateTime } from "@/features/hr/ui";
import { BATCH_STATUS_TONE, createPayoutBatch, getPayoutBatches, getPayoutProvider, type BatchSummary, type CreateResult, type ProviderInfo } from "@/lib/payoutsApi";
import { money } from "../payrollUtils";

/**
 * Payout batches: all of them (Payroll page, Payouts tab), or one run's with a button to pay it through the provider
 * (run drawer, when `runId` is given and the run is finalized).
 */
export function PayoutBatchesPanel({ runId, canCreate = false, onChanged }: { runId?: string; canCreate?: boolean; onChanged?: () => void }) {
  const { authenticatedFetch } = useStaffSession();
  const { can } = useHrAccess();
  const [rows, setRows] = useState<BatchSummary[] | null>(null);
  const [provider, setProvider] = useState<ProviderInfo | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [created, setCreated] = useState<CreateResult | null>(null);

  const load = useCallback(async () => {
    setError("");
    try {
      const [list, info] = await Promise.all([
        authenticatedFetch((s) => getPayoutBatches(s, runId)),
        authenticatedFetch((s) => getPayoutProvider(s)),
      ]);
      setRows(list);
      setProvider(info);
    } catch (err) {
      setError(errorMessage(err, "Could not load payouts"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [runId]);

  useEffect(() => { void load(); }, [load]);

  async function create() {
    if (!runId) return;
    setBusy(true);
    setError("");
    try {
      setCreated(await authenticatedFetch((s) => createPayoutBatch(s, runId)));
      onChanged?.();
      void load();
    } catch (err) {
      setError(errorMessage(err, "Could not prepare the payout"));
    } finally {
      setBusy(false);
    }
  }

  const open = rows?.some((b) => b.status !== "CANCELLED" && b.status !== "SUCCESSFUL") ?? false;

  return (
    <section className={runId ? "grid gap-3 rounded-xl border border-line p-3" : "panel grid gap-3"} aria-label="Provider payouts">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <h3 className={runId ? "text-sm font-semibold" : "heading-md"}>Pay through the payout provider</h3>
          <p className="text-xs text-ink-muted">
            Prepare a batch, have someone else approve it, then send. Payslips are marked paid only when the provider confirms the transfer.
          </p>
        </div>
        {runId && canCreate && can("hr.payroll.pay") ? (
          <button type="button" className="btn btn-primary btn-sm" disabled={busy || open} title={open ? "Finish or cancel the open batch first" : undefined} onClick={create}>
            <Icon name="cash" size={16} /> Prepare payout
          </button>
        ) : null}
      </div>
      {provider && !provider.configured ? (
        <p className="alert alert-warning text-sm" role="status">{provider.message ?? "No payout provider is configured; batches can be prepared and approved but not sent."}</p>
      ) : null}
      {created ? (
        <div className="alert alert-success grid gap-1 text-sm" role="status">
          <p>
            Batch {created.batch.summary.batchNumber} prepared: {created.batch.summary.payments} payment{created.batch.summary.payments === 1 ? "" : "s"},{" "}
            {money(created.batch.summary.total, created.batch.summary.currency)}.{" "}
            <Link className="font-semibold underline" href={`/hr/payroll/payouts/${created.batch.summary.id}`}>Review and submit it</Link>
          </p>
          {created.excluded.length ? (
            <ul className="grid gap-0.5">
              {created.excluded.map((x) => <li key={x.employeeId}>Not included: {x.employeeName} ({x.reason})</li>)}
            </ul>
          ) : null}
        </div>
      ) : null}
      {error ? <ErrorState message={error} onRetry={load} /> : null}
      {!rows ? <Skeleton className="h-16 w-full" /> : rows.length === 0 ? (
        runId ? <p className="text-sm text-ink-soft">No payout batches for this run yet.</p>
          : <EmptyState compact icon="cash" title="No payout batches" description="Open a finalized payroll run and choose Prepare payout." />
      ) : (
        <div className="overflow-x-auto">
          <table className="data-table">
            <thead><tr><th>Batch</th>{runId ? null : <th>Run</th>}<th className="num">Payments</th><th className="num">Total</th><th className="num">Paid</th><th>Status</th><th>Prepared</th></tr></thead>
            <tbody>
              {rows.map((b) => (
                <tr key={b.id}>
                  <td className="font-semibold"><Link className="hover:underline" href={`/hr/payroll/payouts/${b.id}`}>{b.batchNumber}</Link></td>
                  {runId ? null : <td className="text-sm">{b.runNumber}<p className="text-xs text-ink-muted">{b.branchName}</p></td>}
                  <td className="num tabular">{b.payments}</td>
                  <td className="num tabular">{money(b.total, b.currency)}</td>
                  <td className="num tabular">{money(b.paid, b.currency)}</td>
                  <td>
                    <span className={`badge badge-dot ${BATCH_STATUS_TONE[b.status]}`}>{humanize(b.status)}</span>
                    {b.unconfirmed > 0 ? <p className="text-xs text-danger-on">{b.unconfirmed} awaiting confirmation</p> : null}
                  </td>
                  <td className="text-sm">{formatDateTime(b.createdAt)}<p className="text-xs text-ink-muted">{b.createdBy}</p></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
