"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useState, type ReactNode } from "react";
import { Icon } from "@/components/Icon";
import { Modal } from "@/components/Modal";
import { Skeleton } from "@/components/Skeleton";
import { ErrorState, PageHeader, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { useHrAccess } from "@/features/hr/HrAccessContext";
import { money } from "@/features/hr/payroll/payrollUtils";
import { Field, HrGuard, errorMessage, formatDateTime } from "@/features/hr/ui";
import {
  BATCH_STATUS_TONE,
  ITEM_STATUS_TONE,
  STARTED,
  approvePayoutBatch,
  cancelPayout,
  cancelPayoutBatch,
  checkPayout,
  getPayoutBatch,
  itemActions,
  rejectPayoutBatch,
  removePayoutItem,
  retryPayout,
  sendPayoutBatch,
  submitPayoutBatch,
  totalMatches,
  type BatchDetail,
  type PayoutItem,
} from "@/lib/payoutsApi";

export default function PayoutBatchPage() {
  return (
    <HrGuard anyOf={["hr.payroll.pay", "hr.payroll.approve", "hr.payroll.view"]}>
      <Batch />
    </HrGuard>
  );
}

type Dialog = "submit" | "approve" | "reject" | "cancel" | "send" | { takeOut: PayoutItem } | null;

function Batch() {
  const { id } = useParams<{ id: string }>();
  const { authenticatedFetch } = useStaffSession();
  const { can } = useHrAccess();
  const [detail, setDetail] = useState<BatchDetail | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [dialog, setDialog] = useState<Dialog>(null);
  const [typedTotal, setTypedTotal] = useState("");
  const [note, setNote] = useState("");
  const [openItem, setOpenItem] = useState<string | null>(null);

  const load = useCallback(async () => {
    setError("");
    try {
      setDetail(await authenticatedFetch((s) => getPayoutBatch(s, id)));
    } catch (err) {
      setError(errorMessage(err, "Could not load the payout batch"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);

  useEffect(() => { void load(); }, [load]);

  async function run(action: () => Promise<unknown>, done: string, reload = true) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const result = await action();
      if (result && typeof result === "object" && "summary" in result) setDetail(result as BatchDetail);
      else if (reload) await load();
      setNotice(done);
      setDialog(null);
      setTypedTotal("");
      setNote("");
    } catch (err) {
      setError(errorMessage(err, "That did not work"));
      if (reload) await load();
    } finally {
      setBusy(false);
    }
  }

  if (!detail) return error ? <ErrorState message={error} onRetry={load} /> : <Skeleton className="h-64 w-full" />;
  const b = detail.summary;
  const started = STARTED.includes(b.status);
  const canPay = can("hr.payroll.pay");
  const canApprove = can("hr.payroll.approve");

  return (
    <div className="grid gap-5">
      <Link href="/hr/payroll" className="btn btn-ghost btn-sm w-fit"><Icon name="arrowLeft" size={16} /> Payroll</Link>
      <PageHeader eyebrow={`Payout · ${b.runNumber ?? ""}`} title={b.batchNumber} icon="cash"
        description={`${b.payments} payment${b.payments === 1 ? "" : "s"} · ${money(b.total, b.currency)} · ${b.branchName ?? ""} · via ${detail.provider === "none" ? "no provider" : detail.provider}`}
        actions={(
          <div className="flex flex-wrap gap-2">
            <span className={`badge badge-dot ${BATCH_STATUS_TONE[b.status]} self-center`}>{humanize(b.status)}</span>
            {b.status === "DRAFT" && canPay ? <button type="button" className="btn btn-primary btn-md" disabled={busy} onClick={() => setDialog("submit")}>Submit for approval</button> : null}
            {b.status === "PENDING_APPROVAL" && canApprove ? (
              <>
                <button type="button" className="btn btn-primary btn-md" disabled={busy} onClick={() => setDialog("approve")}>Approve</button>
                <button type="button" className="btn btn-ghost btn-md" disabled={busy} onClick={() => setDialog("reject")}>Send back</button>
              </>
            ) : null}
            {b.status === "APPROVED" && canPay ? (
              <button type="button" className="btn btn-primary btn-md" disabled={busy || !detail.providerConfigured} onClick={() => setDialog("send")}>
                <Icon name="cash" size={16} /> Send payments
              </button>
            ) : null}
            {(b.status === "DRAFT" || b.status === "PENDING_APPROVAL" || b.status === "APPROVED") && (canPay || canApprove) ? (
              <button type="button" className="btn btn-ghost btn-md" disabled={busy} onClick={() => setDialog("cancel")}>Cancel batch</button>
            ) : null}
          </div>
        )} />

      {!detail.providerConfigured ? <p className="alert alert-warning" role="status">{detail.providerMessage}</p> : null}
      {b.status === "FAILED" ? <p className="alert alert-danger">Some payments failed or were reversed. Check, retry, or take them out and pay those people another way.</p> : null}
      {b.unconfirmed > 0 ? (
        <p className="alert alert-warning">
          {b.unconfirmed} payment{b.unconfirmed === 1 ? " has" : "s have"} no confirmed outcome yet. They are checked with the provider automatically and are never resent before that check.
        </p>
      ) : null}
      {notice ? <p className="alert alert-info" role="status">{notice}</p> : null}
      {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}

      <section className="panel grid gap-2 text-sm sm:grid-cols-4">
        <Step label="Prepared" who={b.createdBy} at={b.createdAt} />
        <Step label="Submitted" who={b.submittedBy} at={b.submittedAt} />
        <Step label="Approved" who={b.approvedBy} at={b.approvedAt} />
        <Step label="Sent" who={b.startedBy} at={b.startedAt} />
        {b.decisionNote ? <p className="sm:col-span-4"><strong>Approver&apos;s note:</strong> {b.decisionNote}</p> : null}
        {b.cancelReason ? <p className="sm:col-span-4"><strong>Cancelled:</strong> {b.cancelReason} ({b.cancelledBy})</p> : null}
        <p className="sm:col-span-4 text-ink-soft">Paid so far: <strong className="tabular">{money(b.paid, b.currency)}</strong> of {money(b.total, b.currency)}</p>
      </section>

      <section className="panel grid gap-2">
        <h2 className="heading-md">Payments</h2>
        <div className="overflow-x-auto">
          <table className="data-table">
            <thead><tr><th>Employee</th><th>To</th><th className="num">Amount</th><th>Status</th><th>Reference</th><th /></tr></thead>
            <tbody>
              {detail.items.map((i) => {
                const actions = itemActions(i, started);
                return (
                  <tr key={i.id}>
                    <td className="font-semibold">{i.employeeName}<p className="text-xs font-normal text-ink-muted">{i.employeeNumber}</p></td>
                    <td className="text-sm">{humanize(i.method)}<p className="text-xs text-ink-muted">{i.destination}</p></td>
                    <td className="num tabular">{money(i.amount, b.currency)}</td>
                    <td>
                      <span className={`badge badge-dot ${ITEM_STATUS_TONE[i.status]}`}>{humanize(i.status)}</span>
                      {i.statusUnknown ? <p className="text-xs text-danger-on">Outcome not confirmed</p> : null}
                      {i.failureReason ? <p className="max-w-xs text-xs text-ink-muted">{i.failureReason}</p> : null}
                    </td>
                    <td className="text-xs">
                      <span className="font-mono">{i.reference}</span>
                      {i.attempt > 1 ? <p className="text-ink-muted">Attempt {i.attempt}</p> : null}
                      {i.events.length ? (
                        <button type="button" className="block text-ink-soft hover:underline" onClick={() => setOpenItem(openItem === i.id ? null : i.id)}>
                          {openItem === i.id ? "Hide history" : `History (${i.events.length})`}
                        </button>
                      ) : null}
                      {openItem === i.id ? (
                        <ul className="mt-1 grid gap-0.5">
                          {i.events.map((e, n) => (
                            <li key={n}>{formatDateTime(e.at)} · {humanize(e.action)} · {humanize(e.outcome)}{e.providerStatus ? ` (${e.providerStatus})` : ""}{e.message ? `: ${e.message}` : ""}</li>
                          ))}
                        </ul>
                      ) : null}
                    </td>
                    <td className="whitespace-nowrap text-right">
                      <div className="flex justify-end gap-1">
                        {b.status === "DRAFT" && canPay ? (
                          <button type="button" className="btn btn-ghost btn-sm" disabled={busy}
                            onClick={() => run(() => authenticatedFetch((s) => removePayoutItem(s, id, i.id)), `${i.employeeName} removed from the batch.`)}>Remove</button>
                        ) : null}
                        {actions.check && (canPay || canApprove) ? (
                          <button type="button" className="btn btn-ghost btn-sm" disabled={busy}
                            onClick={() => run(() => authenticatedFetch((s) => checkPayout(s, i.id)), "Status checked with the provider.")}>Check</button>
                        ) : null}
                        {actions.retry && canPay && detail.providerConfigured ? (
                          <button type="button" className="btn btn-secondary btn-sm" disabled={busy}
                            onClick={() => run(() => authenticatedFetch((s) => retryPayout(s, i.id)), "Checked with the provider first; resent only if the earlier attempt did not go through.")}>Retry</button>
                        ) : null}
                        {actions.takeOut && canPay ? (
                          <button type="button" className="btn btn-ghost btn-sm" disabled={busy} onClick={() => setDialog({ takeOut: i })}>Take out</button>
                        ) : null}
                      </div>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </section>

      {dialog === "submit" ? (
        <Confirm title="Submit for approval" busy={busy} onClose={() => setDialog(null)} action="Submit"
          onConfirm={() => run(() => authenticatedFetch((s) => submitPayoutBatch(s, id)), "Submitted. Someone else with payroll approval must approve it.")}>
          <p className="text-sm">Someone other than you must approve these {b.payments} payments ({money(b.total, b.currency)}) before anything is sent.</p>
        </Confirm>
      ) : null}
      {dialog === "approve" ? (
        <Confirm title="Approve payments" busy={busy} onClose={() => setDialog(null)} action="Approve" disabled={!totalMatches(typedTotal, b.total)}
          onConfirm={() => run(() => authenticatedFetch((s) => approvePayoutBatch(s, id, Number(typedTotal.replace(/[^0-9.]/g, "")), note || undefined)), "Approved. It can now be sent.")}>
          <div className="grid gap-3">
            <p className="text-sm">
              You are authorising <strong>{b.payments}</strong> transfers totalling <strong>{money(b.total, b.currency)}</strong> to the accounts listed.
              Type the total to confirm.
            </p>
            <Field label="Total"><input className="input tabular" inputMode="decimal" value={typedTotal} placeholder={b.total.toFixed(2)} onChange={(e) => setTypedTotal(e.target.value)} /></Field>
            <Field label="Note (optional)"><input className="input" maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} /></Field>
          </div>
        </Confirm>
      ) : null}
      {dialog === "reject" ? (
        <Confirm title="Send back to draft" busy={busy} onClose={() => setDialog(null)} action="Send back"
          onConfirm={() => run(() => authenticatedFetch((s) => rejectPayoutBatch(s, id, note || undefined)), "Sent back to draft.")}>
          <Field label="What needs to change?"><input className="input" maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} /></Field>
        </Confirm>
      ) : null}
      {dialog === "cancel" ? (
        <Confirm title="Cancel batch" busy={busy} onClose={() => setDialog(null)} action="Cancel batch" danger disabled={!note.trim()}
          onConfirm={() => run(() => authenticatedFetch((s) => cancelPayoutBatch(s, id, note.trim())), "Batch cancelled. Nothing was sent.")}>
          <Field label="Reason"><input className="input" maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} /></Field>
        </Confirm>
      ) : null}
      {dialog === "send" ? (
        <Confirm title="Send payments" busy={busy} onClose={() => setDialog(null)} action="Send now"
          onConfirm={() => run(() => authenticatedFetch((s) => sendPayoutBatch(s, id)), "Sent to the provider. Payslips are marked paid as transfers are confirmed.")}>
          <p className="text-sm">
            This asks {detail.provider} to transfer {money(b.total, b.currency)} to {b.payments} people now. Money will leave the provider balance.
            Payments whose details changed since approval are stopped, not sent.
          </p>
        </Confirm>
      ) : null}
      {dialog && typeof dialog === "object" ? (
        <Confirm title={`Take ${dialog.takeOut.employeeName}'s payment out`} busy={busy} onClose={() => setDialog(null)} action="Take out" disabled={!note.trim()}
          onConfirm={() => run(() => authenticatedFetch((s) => cancelPayout(s, dialog.takeOut.id, note.trim())), "Payment taken out. Pay this person another way and record it on the run.")}>
          <div className="grid gap-2">
            <p className="text-sm">The provider reported this payment as {dialog.takeOut.status.toLowerCase()}, so no money went out with it.</p>
            <Field label="Reason"><input className="input" maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} /></Field>
          </div>
        </Confirm>
      ) : null}
    </div>
  );
}

function Step({ label, who, at }: { label: string; who?: string | null; at?: string | null }) {
  return (
    <div>
      <p className="text-xs text-ink-muted">{label}</p>
      <p className="font-semibold">{at ? formatDateTime(at) : "—"}</p>
      {who ? <p className="text-xs text-ink-soft">{who}</p> : null}
    </div>
  );
}

function Confirm({ title, action, busy, danger = false, disabled = false, onClose, onConfirm, children }: {
  title: string; action: string; busy: boolean; danger?: boolean; disabled?: boolean; onClose: () => void; onConfirm: () => void; children: ReactNode;
}) {
  return (
    <Modal open title={title} onClose={onClose}
      footer={(
        <div className="flex w-full justify-end gap-2">
          <button type="button" className="btn btn-ghost btn-md" onClick={onClose}>Back</button>
          <button type="button" className={`btn btn-md ${danger ? "btn-danger" : "btn-primary"}`} disabled={busy || disabled} onClick={onConfirm}>{action}</button>
        </div>
      )}>
      {children}
    </Modal>
  );
}
