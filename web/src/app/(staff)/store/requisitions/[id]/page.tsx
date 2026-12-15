"use client";

import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { Drawer } from "@/components/Drawer";
import { Icon } from "@/components/Icon";
import { Modal } from "@/components/Modal";
import { ErrorState, PageHeader, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { RequisitionForm } from "@/features/store/RequisitionForm";
import { ClassBadge, Detail, Field, StoreBadge, StoreTabs, TableSkeleton, errorMessage, formatDate, formatDateTime, todayIso } from "@/features/store/ui";
import {
  APPROVAL_MODE_LABELS, approveRequisition, getRequisition, getStaff, getStores, getWaybills, issueStock, newRequestKey, qty, requisitionAction,
  type RequisitionAction, type RequisitionDetail, type StaffOption, type Store, type WaybillSummary,
} from "@/lib/storeApi";

export default function RequisitionDetailPage() {
  const { id } = useParams<{ id: string }>();
  const { authenticatedFetch } = useStaffSession();
  const router = useRouter();
  const [data, setData] = useState<RequisitionDetail | null>(null);
  const [waybills, setWaybills] = useState<WaybillSummary[]>([]);
  const [stores, setStores] = useState<Store[]>([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState("");
  const [decision, setDecision] = useState<RequisitionAction | null>(null);
  const [approving, setApproving] = useState(false);
  const [issuing, setIssuing] = useState(false);
  const [editing, setEditing] = useState(false);

  const load = useCallback(async () => {
    setError("");
    try {
      const detail = await authenticatedFetch((s) => getRequisition(s, id));
      setData(detail);
      const wb = await authenticatedFetch((s) => getWaybills(s, { q: detail.summary.number, size: 50 }));
      setWaybills(wb.items.filter((w) => w.requisitionId === detail.summary.id));
    } catch (err) {
      setError(errorMessage(err, "Could not load the requisition"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);

  useEffect(() => { void load(); }, [load]);
  useEffect(() => {
    void authenticatedFetch((s) => getStores(s)).then(setStores).catch(() => setStores([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function submit() {
    if (!data) return;
    setBusy(true);
    setActionError("");
    try {
      setData(await authenticatedFetch((s) => requisitionAction(s, id, "submit", { version: data.version })));
    } catch (err) {
      setActionError(errorMessage(err, "Could not submit"));
    } finally {
      setBusy(false);
    }
  }

  if (error) return <ErrorState message={error} onRetry={load} />;
  if (!data) return <TableSkeleton />;
  const r = data.summary;
  const a = data.actions;

  return (
    <div className="grid gap-6">
      <PageHeader
        eyebrow="Store requisition"
        title={r.number}
        icon="clipboard"
        description={r.purpose ?? undefined}
        actions={(
          <>
            {a.edit ? <button type="button" className="btn btn-secondary btn-md" onClick={() => setEditing(true)}><Icon name="edit" size={16} /> Edit</button> : null}
            {a.submit ? <button type="button" className="btn btn-primary btn-md" onClick={() => void submit()} disabled={busy}>Submit</button> : null}
            {a.endorse ? <button type="button" className="btn btn-primary btn-md" onClick={() => setDecision("endorse")}>Endorse</button> : null}
            {a.approve ? <button type="button" className="btn btn-primary btn-md" onClick={() => setApproving(true)}><Icon name="check" size={16} /> Approve</button> : null}
            {a.reject ? <button type="button" className="btn btn-secondary btn-md" onClick={() => setDecision("reject")}>Reject</button> : null}
            {a.issue ? <button type="button" className="btn btn-primary btn-md" onClick={() => setIssuing(true)}><Icon name="box" size={16} /> Issue stock</button> : null}
            {a.closeRemaining ? <button type="button" className="btn btn-secondary btn-md" onClick={() => setDecision("close-remaining")}>Close remaining</button> : null}
            {a.cancel ? <button type="button" className="btn btn-ghost btn-md text-danger-on" onClick={() => setDecision("cancel")}>Cancel</button> : null}
          </>
        )}
      />
      <StoreTabs />
      {actionError ? <p className="alert alert-danger" role="alert">{actionError}</p> : null}

      <section className="panel grid gap-4">
        <div className="flex flex-wrap items-center gap-3"><StoreBadge status={r.status} />
          <span className="text-sm text-ink-soft">{r.stage}</span>
          {r.approvalMode ? <span className="badge badge-neutral" title="Approval route fixed when the requisition was submitted">{APPROVAL_MODE_LABELS[r.approvalMode]}</span> : null}{r.hasReturnables ? <span className="badge badge-warning">Includes returnable items</span> : null}</div>
        <dl className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <Detail label="Department" value={r.departmentName} />
          <Detail label="Store" value={`${r.storeName}${r.branchName ? ` · ${r.branchName}` : ""}`} />
          <Detail label="Requested by" value={r.requestedByName} />
          <Detail label="Needed by" value={formatDate(r.requiredDate)} />
          <Detail label="Destination" value={data.destination} />
          <Detail label="Submitted" value={formatDateTime(r.submittedAt)} />
          <Detail label="Endorsed" value={data.endorsedByName ? `${data.endorsedByName} · ${formatDateTime(data.endorsedAt)}` : null} />
          <Detail label="Approved" value={data.approvedByName ? `${data.approvedByName} · ${formatDateTime(data.approvedAt)}` : null} />
        </dl>
        {data.rejectionReason ? <p className="alert alert-danger">Rejected by {data.rejectedByName}: {data.rejectionReason}</p> : null}
        {data.cancelReason ? <p className="alert alert-warning">Cancelled by {data.cancelledByName}: {data.cancelReason}</p> : null}
        {data.notes ? <p className="text-sm text-ink-soft">{data.notes}</p> : null}
      </section>

      <section className="panel grid gap-3">
        <h2 className="heading-sm">Items</h2>
        <div className="overflow-x-auto">
          <table className="data-table">
            <thead><tr><th>Item</th><th>Type</th><th className="text-right">Requested</th><th className="text-right">Approved</th><th className="text-right">Issued</th><th className="text-right">Cancelled</th><th className="text-right">Remaining</th><th className="text-right">In store</th><th>Return by</th></tr></thead>
            <tbody>
              {data.lines.map((l) => (
                <tr key={l.id}>
                  <td className="font-semibold">{l.itemName}<p className="text-xs text-ink-muted">{l.sku}{l.overrideReason ? ` · ${l.overrideReason}` : ""}</p></td>
                  <td><ClassBadge value={l.classification} overridden={l.classificationOverridden} /></td>
                  <td className="text-right tabular">{qty(l.requestedQty)} {l.unitCode}</td>
                  <td className="text-right tabular">{qty(l.approvedQty)}</td>
                  <td className="text-right tabular">{qty(l.issuedQty)}</td>
                  <td className="text-right tabular">{qty(l.cancelledQty)}</td>
                  <td className="text-right tabular font-semibold">{qty(l.remainingQty)}</td>
                  <td className="text-right tabular">{qty(l.availableInStore)}</td>
                  <td>{l.classification === "RETURNABLE" ? formatDate(l.expectedReturnDate) : "—"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      <div className="grid gap-4 lg:grid-cols-2">
        <section className="panel grid gap-3">
          <h2 className="heading-sm">Waybills</h2>
          {waybills.length === 0 ? <p className="text-sm text-ink-muted">Nothing has been issued against this requisition yet.</p> : (
            <ul className="grid divide-y divide-line">
              {waybills.map((w) => (
                <li key={w.id} className="flex items-center justify-between gap-3 py-2 text-sm">
                  <span><Link href={`/store/waybills/${w.id}`} className="font-semibold hover:text-brand">{w.number}</Link><span className="text-ink-muted"> · {w.recipientName} · {formatDateTime(w.issuedAt)}</span></span>
                  <span className="flex gap-1"><StoreBadge status={w.status} />{w.documentStatus !== "NOT_REQUIRED" ? <StoreBadge status={w.documentStatus} /> : null}</span>
                </li>
              ))}
            </ul>
          )}
        </section>
        <section className="panel grid gap-3">
          <h2 className="heading-sm">Approval history</h2>
          <ol className="grid gap-2">
            {data.history.map((h, i) => (
              <li key={i} className="grid gap-0.5 border-l-2 border-line pl-3 text-sm">
                <span className="font-semibold">{humanize(h.action)}</span>
                <span className="text-ink-muted">{h.actorName ?? "System"} · {formatDateTime(h.at)}</span>
                {h.comment ? <span className="text-ink-soft">{h.comment}</span> : null}
              </li>
            ))}
          </ol>
        </section>
      </div>

      {decision ? <DecisionModal requisition={data} action={decision} onClose={() => setDecision(null)} onDone={(d) => { setDecision(null); setData(d); }} /> : null}
      {approving ? <ApproveModal requisition={data} onClose={() => setApproving(false)} onDone={(d) => { setApproving(false); setData(d); }} /> : null}
      <IssueDrawer open={issuing} requisition={data} onClose={() => setIssuing(false)} onIssued={(waybillId) => { setIssuing(false); router.push(`/store/waybills/${waybillId}`); }} />
      <RequisitionForm open={editing} stores={stores} existing={data} onClose={() => setEditing(false)} onSaved={(d) => { setEditing(false); setData(d); }} />
    </div>
  );
}

const decisionCopy: Record<RequisitionAction, { title: string; label: string; required: boolean; danger: boolean; text: string }> = {
  submit: { title: "Submit", label: "Submit", required: false, danger: false, text: "" },
  endorse: { title: "Endorse requisition", label: "Endorse", required: false, danger: false, text: "Confirm the department needs these items. It then goes to the store approver." },
  reject: { title: "Reject requisition", label: "Reject", required: true, danger: true, text: "The requester will see your reason. Nothing is issued." },
  cancel: { title: "Cancel requisition", label: "Cancel requisition", required: true, danger: true, text: "Nothing more can be issued against it. Items already issued stay issued." },
  "close-remaining": { title: "Close the remaining quantities", label: "Close remaining", required: true, danger: false, text: "Marks what has not been issued as cancelled, for example when the store cannot supply it." },
};

function DecisionModal({ requisition, action, onClose, onDone }: {
  requisition: RequisitionDetail; action: RequisitionAction; onClose: () => void; onDone: (d: RequisitionDetail) => void;
}) {
  const { authenticatedFetch } = useStaffSession();
  const copy = decisionCopy[action];
  const [comment, setComment] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function confirm() {
    setBusy(true);
    setError("");
    try {
      onDone(await authenticatedFetch((s) => requisitionAction(s, requisition.summary.id, action, { comment: comment || undefined, version: requisition.version })));
    } catch (err) {
      setError(errorMessage(err, "Could not complete that"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open title={copy.title} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onClose} disabled={busy}>Back</button>
          <button type="button" className={`btn ${copy.danger ? "btn-danger" : "btn-primary"} btn-sm`} onClick={() => void confirm()} disabled={busy || (copy.required && !comment.trim())}>
            {busy ? "Working…" : copy.label}
          </button>
        </>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <p className="text-sm text-ink-soft">{copy.text}</p>
        <Field label={copy.required ? "Reason" : "Comment (optional)"}><textarea className="input" rows={3} value={comment} onChange={(e) => setComment(e.target.value)} maxLength={500} /></Field>
      </div>
    </Modal>
  );
}

function ApproveModal({ requisition, onClose, onDone }: { requisition: RequisitionDetail; onClose: () => void; onDone: (d: RequisitionDetail) => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [amounts, setAmounts] = useState<Record<string, string>>(() => Object.fromEntries(requisition.lines.map((l) => [l.id, String(l.requestedQty)])));
  const [comment, setComment] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function approve() {
    setBusy(true);
    setError("");
    try {
      onDone(await authenticatedFetch((s) => approveRequisition(s, requisition.summary.id, {
        lines: requisition.lines.map((l) => ({ lineId: l.id, approvedQuantity: Number(amounts[l.id] || 0) })),
        comment: comment || undefined, version: requisition.version,
      })));
    } catch (err) {
      setError(errorMessage(err, "Could not approve"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open title={`Approve ${requisition.summary.number}`} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onClose} disabled={busy}>Back</button>
          <button type="button" className="btn btn-primary btn-sm" onClick={() => void approve()} disabled={busy}>{busy ? "Approving…" : "Approve"}</button>
        </>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <p className="text-sm text-ink-soft">Approve the full quantity or reduce it. A line set to 0 will not be issued.</p>
        {requisition.lines.map((l) => (
          <div key={l.id} className="grid grid-cols-[1fr_8rem] items-end gap-2">
            <div className="text-sm"><p className="font-semibold">{l.itemName}</p><p className="text-xs text-ink-muted">Requested {qty(l.requestedQty)} {l.unitCode} · {qty(l.availableInStore)} in store</p></div>
            <Field label={`Approve (${l.unitCode})`}>
              <input className="input" type="number" min="0" max={l.requestedQty} step={l.decimalUnit ? "any" : "1"} value={amounts[l.id]} onChange={(e) => setAmounts((m) => ({ ...m, [l.id]: e.target.value }))} />
            </Field>
          </div>
        ))}
        <Field label="Comment (optional)"><textarea className="input" rows={2} value={comment} onChange={(e) => setComment(e.target.value)} maxLength={500} /></Field>
      </div>
    </Modal>
  );
}

function IssueDrawer({ open, requisition, onClose, onIssued }: { open: boolean; requisition: RequisitionDetail; onClose: () => void; onIssued: (waybillId: string) => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [staff, setStaff] = useState<StaffOption[]>([]);
  const [recipient, setRecipient] = useState(requisition.summary.requestedById);
  const [amounts, setAmounts] = useState<Record<string, string>>({});
  const [returnDates, setReturnDates] = useState<Record<string, string>>({});
  const [cancelRest, setCancelRest] = useState<Record<string, boolean>>({});
  const [shortfallReason, setShortfallReason] = useState("");
  const [notes, setNotes] = useState("");
  const [requestKey, setRequestKey] = useState(newRequestKey());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const open_ = requisition.lines.filter((l) => l.remainingQty > 0);

  useEffect(() => {
    if (!open) return;
    setError("");
    setRequestKey(newRequestKey());
    setRecipient(requisition.summary.requestedById);
    setAmounts(Object.fromEntries(open_.map((l) => [l.id, String(Math.min(l.remainingQty, Math.max(0, l.availableInStore ?? 0)))])));
    setReturnDates(Object.fromEntries(open_.map((l) => [l.id, l.expectedReturnDate ?? ""])));
    setCancelRest({});
    void authenticatedFetch((s) => getStaff(s, { branchId: requisition.summary.branchId ?? undefined })).then(setStaff).catch(() => setStaff([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open]);

  const anyCancel = Object.values(cancelRest).some(Boolean);

  async function issue() {
    setBusy(true);
    setError("");
    try {
      const wb = await authenticatedFetch((s) => issueStock(s, requisition.summary.id, {
        requestKey, recipientUserId: recipient, shortfallReason: anyCancel ? shortfallReason : null, notes: notes || null, version: requisition.version,
        lines: open_.map((l) => ({
          lineId: l.id, quantity: Number(amounts[l.id] || 0),
          expectedReturnDate: l.classification === "RETURNABLE" && returnDates[l.id] ? returnDates[l.id] : null, cancelRest: !!cancelRest[l.id],
        })),
      }));
      onIssued(wb.id);
    } catch (err) {
      setError(errorMessage(err, "Could not issue the stock"));
    } finally {
      setBusy(false);
    }
  }

  const sorted = [...staff].sort((x, y) => (x.departmentId === requisition.summary.departmentId ? -1 : 0) - (y.departmentId === requisition.summary.departmentId ? -1 : 0));

  return (
    <Drawer open={open} title={`Issue against ${requisition.summary.number}`} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-md" onClick={onClose} disabled={busy}>Cancel</button>
          <button type="button" className="btn btn-primary btn-md" onClick={() => void issue()} disabled={busy || !recipient || (anyCancel && !shortfallReason.trim())}>
            {busy ? "Issuing…" : "Issue and create waybill"}
          </button>
        </>
      )}>
      <div className="grid gap-4">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <p className="text-sm text-ink-soft">Stock leaves the store as soon as you confirm. Returnable items are recorded as on loan to the recipient until they come back.</p>
        <Field label="Received by" hint="The recipient signs the waybill. You cannot issue to yourself.">
          <select className="select" value={recipient} onChange={(e) => setRecipient(e.target.value)}>
            {sorted.map((p) => <option key={p.id} value={p.id}>{p.name}{p.staffNumber ? ` · ${p.staffNumber}` : ""}{p.departmentName ? ` · ${p.departmentName}` : ""}</option>)}
          </select>
        </Field>
        {open_.map((l) => (
          <div key={l.id} className="grid gap-2 rounded-lg border border-line p-3">
            <div className="flex items-center justify-between gap-2">
              <div className="text-sm"><p className="font-semibold">{l.itemName}</p><p className="text-xs text-ink-muted">Remaining {qty(l.remainingQty)} {l.unitCode} · {qty(l.availableInStore)} in store</p></div>
              <ClassBadge value={l.classification} />
            </div>
            <div className="grid gap-2 sm:grid-cols-2">
              <Field label={`Issue now (${l.unitCode})`}>
                <input className="input" type="number" min="0" max={l.remainingQty} step={l.decimalUnit ? "any" : "1"} value={amounts[l.id] ?? ""} onChange={(e) => setAmounts((m) => ({ ...m, [l.id]: e.target.value }))} />
              </Field>
              {l.classification === "RETURNABLE" ? (
                <Field label="Return by"><input className="input" type="date" min={todayIso()} value={returnDates[l.id] ?? ""} onChange={(e) => setReturnDates((m) => ({ ...m, [l.id]: e.target.value }))} /></Field>
              ) : null}
            </div>
            <label className="flex items-center gap-2 text-sm text-ink-soft">
              <input type="checkbox" checked={!!cancelRest[l.id]} onChange={(e) => setCancelRest((m) => ({ ...m, [l.id]: e.target.checked }))} />
              Cancel whatever is left of this line after this issue
            </label>
          </div>
        ))}
        {anyCancel ? <Field label="Why can the rest not be supplied?"><input className="input" value={shortfallReason} onChange={(e) => setShortfallReason(e.target.value)} maxLength={500} /></Field> : null}
        <Field label="Notes on the waybill"><textarea className="input" rows={2} value={notes} onChange={(e) => setNotes(e.target.value)} maxLength={1000} /></Field>
      </div>
    </Drawer>
  );
}
