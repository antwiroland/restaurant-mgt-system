"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { Icon } from "@/components/Icon";
import { Modal } from "@/components/Modal";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, ErrorState, PageHeader, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { useHrAccess } from "@/features/hr/HrAccessContext";
import { CycleModal } from "@/features/hr/performance/CyclesPanel";
import { ReviewDrawer } from "@/features/hr/performance/ReviewDrawer";
import { Field, HrGuard, errorMessage, formatDate } from "@/features/hr/ui";
import { getBranches, saveDownloadedFile, type BranchRecord } from "@/lib/apiClient";
import { getDepartments, listEmployees, type Department, type EmployeeSummary } from "@/lib/hrApi";
import {
  CYCLE_STATUS_TONE,
  REVIEW_STATUS_TONE,
  addParticipants,
  closeCycle,
  exportCycle,
  getCycle,
  openCycle,
  type CycleDetail,
} from "@/lib/performanceApi";

export default function CyclePage() {
  return (
    <HrGuard anyOf={["hr.performance.manage"]}>
      <Cycle />
    </HrGuard>
  );
}

function Cycle() {
  const { id } = useParams<{ id: string }>();
  const { authenticatedFetch } = useStaffSession();
  const [detail, setDetail] = useState<CycleDetail | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [adding, setAdding] = useState(false);
  const [editing, setEditing] = useState(false);
  const [confirm, setConfirm] = useState<"open" | "close" | null>(null);
  const [openReview, setOpenReview] = useState<string | null>(null);
  const [filter, setFilter] = useState("");

  const load = useCallback(async () => {
    setError("");
    try {
      setDetail(await authenticatedFetch((s) => getCycle(s, id)));
    } catch (err) {
      setError(errorMessage(err, "Could not load the cycle"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);

  useEffect(() => { void load(); }, [load]);

  async function changeStatus(action: "open" | "close") {
    setBusy(true);
    setError("");
    try {
      setDetail(await authenticatedFetch((s) => (action === "open" ? openCycle(s, id) : closeCycle(s, id))));
      setNotice(action === "open" ? "Cycle opened. Evaluators have been notified." : "Cycle closed.");
    } catch (err) {
      setError(errorMessage(err, "Could not change the cycle"));
    } finally {
      setBusy(false);
      setConfirm(null);
    }
  }

  async function download() {
    try {
      saveDownloadedFile(await authenticatedFetch((s) => exportCycle(s, id)));
    } catch (err) {
      setError(errorMessage(err, "Could not export the cycle"));
    }
  }

  if (!detail) return error ? <ErrorState message={error} onRetry={load} /> : <Skeleton className="h-64 w-full" />;
  const c = detail.cycle;
  const rows = detail.reviews.filter((r) => !filter || r.employeeName.toLowerCase().includes(filter.toLowerCase()) || (r.departmentName ?? "").toLowerCase().includes(filter.toLowerCase()));

  return (
    <div className="grid gap-5">
      <Link href="/hr/performance" className="btn btn-ghost btn-sm w-fit"><Icon name="arrowLeft" size={16} /> Performance</Link>
      <PageHeader eyebrow="Review cycle" title={c.name} icon="star"
        description={`${detail.template.name} · ${formatDate(c.periodStart)} – ${formatDate(c.periodEnd)} · reviews due ${formatDate(c.reviewDue)}${c.selfDue ? `, self-assessments ${formatDate(c.selfDue)}` : ""}`}
        actions={(
          <div className="flex flex-wrap gap-2">
            <span className={`badge badge-dot ${CYCLE_STATUS_TONE[c.status]} self-center`}>{humanize(c.status)}</span>
            {c.status !== "CLOSED" ? <button type="button" className="btn btn-secondary btn-md" onClick={() => setEditing(true)}><Icon name="edit" size={16} /> Edit</button> : null}
            {c.status !== "CLOSED" ? <button type="button" className="btn btn-secondary btn-md" onClick={() => setAdding(true)}><Icon name="plus" size={16} /> Add employees</button> : null}
            {c.status === "DRAFT" ? <button type="button" className="btn btn-primary btn-md" disabled={busy} onClick={() => setConfirm("open")}>Open cycle</button> : null}
            {c.status === "OPEN" ? <button type="button" className="btn btn-primary btn-md" disabled={busy} onClick={() => setConfirm("close")}>Close cycle</button> : null}
            <button type="button" className="btn btn-ghost btn-md" onClick={download}><Icon name="download" size={16} /> CSV</button>
          </div>
        )} />
      {notice ? <p className="alert alert-info" role="status">{notice}</p> : null}
      {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}

      <section className="panel grid gap-3">
        <Field label="Search" className="w-64"><input className="input" value={filter} placeholder="Name or department" onChange={(e) => setFilter(e.target.value)} /></Field>
        {detail.reviews.length === 0 ? (
          <EmptyState compact icon="users" title="No employees in this cycle" description="Add employees one by one, or a whole department or branch." />
        ) : (
          <div className="overflow-x-auto">
            <table className="data-table">
              <thead><tr><th>Employee</th><th>Department</th><th>Branch</th><th className="num">Manager</th><th className="num">Self</th><th className="num">Overall</th><th>Status</th></tr></thead>
              <tbody>
                {rows.map((r) => (
                  <tr key={r.id} className="cursor-pointer" onClick={() => setOpenReview(r.id)}>
                    <td className="font-semibold">{r.employeeName}<p className="text-xs font-normal text-ink-muted">{r.employeeNumber}</p></td>
                    <td className="text-sm">{r.departmentName ?? "—"}</td>
                    <td className="text-sm">{r.branchName ?? "—"}</td>
                    <td className="num tabular">{r.managerScore?.toFixed(2) ?? "—"}</td>
                    <td className="num tabular">{r.selfScore?.toFixed(2) ?? "—"}</td>
                    <td className="num tabular">{r.overallScore != null ? `${r.overallScore.toFixed(2)}` : "—"}{r.ratingLabel ? <p className="text-xs text-ink-muted">{r.ratingLabel}</p> : null}</td>
                    <td>
                      <span className={`badge badge-dot ${REVIEW_STATUS_TONE[r.status]}`}>{humanize(r.status)}</span>
                      {r.overdue ? <span className="badge badge-danger ml-1.5">Overdue</span> : null}
                      {r.pendingEvaluations > 0 && !r.overdue ? <span className="ml-1.5 text-xs text-ink-muted">{r.pendingEvaluations} pending</span> : null}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {confirm ? (
        <Modal open title={confirm === "open" ? "Open this cycle?" : "Close this cycle?"} onClose={() => setConfirm(null)}
          footer={(
            <div className="flex w-full justify-end gap-2">
              <button type="button" className="btn btn-ghost btn-md" onClick={() => setConfirm(null)}>Cancel</button>
              <button type="button" className="btn btn-primary btn-md" disabled={busy} onClick={() => changeStatus(confirm)}>{confirm === "open" ? "Open and notify" : "Close cycle"}</button>
            </div>
          )}>
          <p className="text-sm">
            {confirm === "open"
              ? "Evaluators and employees with self-assessments are notified and can start filling in their evaluations."
              : "Evaluators can no longer submit. You can still finalise and release reviews that have a manager or supervisor evaluation."}
          </p>
        </Modal>
      ) : null}
      {adding ? <AddParticipantsModal cycleId={id} onClose={() => setAdding(false)} onAdded={(d, added) => { setDetail(d); setAdding(false); setNotice(`${added} employee${added === 1 ? "" : "s"} added.`); }} /> : null}
      {editing ? <CycleModal cycle={c} onClose={() => setEditing(false)} onSaved={() => { setEditing(false); void load(); }} /> : null}
      {openReview ? <ReviewDrawer reviewId={openReview} peerReviews={c.peerReviews} cycleOpen={c.status === "OPEN"} onClose={() => setOpenReview(null)} onChanged={() => void load()} /> : null}
    </div>
  );
}

function AddParticipantsModal({ cycleId, onClose, onAdded }: { cycleId: string; onClose: () => void; onAdded: (d: CycleDetail, added: number) => void }) {
  const { authenticatedFetch } = useStaffSession();
  const { access } = useHrAccess();
  const [mode, setMode] = useState<"employees" | "department" | "branch">("employees");
  const [employees, setEmployees] = useState<EmployeeSummary[]>([]);
  const [departments, setDepartments] = useState<Department[]>([]);
  const [branches, setBranches] = useState<BranchRecord[]>([]);
  const [search, setSearch] = useState("");
  const [picked, setPicked] = useState<Set<string>>(new Set());
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    authenticatedFetch((s) => getDepartments(s)).then(setDepartments).catch(() => setDepartments([]));
    authenticatedFetch((s) => getBranches(s)).then((list) => setBranches(list.filter((b) => b.active && (access?.allBranches || access?.branchIds.includes(b.id))))).catch(() => setBranches([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Search on the server, so large directories are not cut at one page.
  useEffect(() => {
    const timer = setTimeout(() => {
      authenticatedFetch((s) => listEmployees(s, { status: "ACTIVE", q: search || undefined, size: 100 }))
        .then((p) => setEmployees(p.items)).catch(() => setEmployees([]));
    }, 250);
    return () => clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [search]);

  function toggle(value: string) {
    setPicked((current) => {
      const next = new Set(current);
      if (next.has(value)) next.delete(value); else next.add(value);
      return next;
    });
  }

  async function submit() {
    if (picked.size === 0) { setError("Choose at least one"); return; }
    setBusy(true);
    setError("");
    const ids = [...picked];
    try {
      const before = (await authenticatedFetch((s) => getCycle(s, cycleId))).reviews.length;
      const d = await authenticatedFetch((s) => addParticipants(s, cycleId,
        mode === "employees" ? { employeeIds: ids } : mode === "department" ? { departmentIds: ids } : { branchIds: ids }));
      onAdded(d, d.reviews.length - before);
    } catch (err) {
      setError(errorMessage(err, "Could not add employees"));
    } finally {
      setBusy(false);
    }
  }

  const list: { id: string; label: string; meta?: string | null }[] = mode === "employees"
    ? employees.map((e) => ({ id: e.id, label: e.fullName, meta: [e.departmentName, e.primaryBranchName].filter(Boolean).join(" · ") }))
    : mode === "department" ? departments.filter((d) => d.active).map((d) => ({ id: d.id, label: d.name }))
    : branches.map((b) => ({ id: b.id, label: b.name }));

  return (
    <Modal open title="Add employees to the cycle" onClose={onClose}
      footer={(
        <div className="flex w-full justify-end gap-2">
          <button type="button" className="btn btn-ghost btn-md" onClick={onClose}>Cancel</button>
          <button type="button" className="btn btn-primary btn-md" disabled={busy || picked.size === 0} onClick={submit}>Add {picked.size > 0 ? picked.size : ""}</button>
        </div>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <div className="segmented" role="tablist">
          {(["employees", "department", "branch"] as const).map((m) => (
            <button key={m} type="button" role="tab" aria-selected={mode === m} onClick={() => { setMode(m); setPicked(new Set()); }}>
              {m === "employees" ? "Employees" : m === "department" ? "By department" : "By branch"}
            </button>
          ))}
        </div>
        <p className="text-xs text-ink-muted">Only active employees in branches you manage are added; people already in the cycle are skipped. Their reporting manager is assigned as evaluator.</p>
        {mode === "employees" ? <input className="input" placeholder="Search employees" value={search} onChange={(e) => setSearch(e.target.value)} /> : null}
        <ul className="grid max-h-72 gap-1 overflow-y-auto">
          {list.map((item) => (
            <li key={item.id}>
              <label className="flex items-center gap-2 rounded-md px-2 py-1.5 text-sm hover:bg-sunken">
                <input type="checkbox" checked={picked.has(item.id)} onChange={() => toggle(item.id)} />
                <span>{item.label}{item.meta ? <span className="ml-1 text-xs text-ink-muted">{item.meta}</span> : null}</span>
              </label>
            </li>
          ))}
          {list.length === 0 ? <li className="text-sm text-ink-soft">Nothing to choose.</li> : null}
        </ul>
      </div>
    </Modal>
  );
}
