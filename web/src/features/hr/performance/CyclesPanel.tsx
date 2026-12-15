"use client";

import Link from "next/link";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { Icon } from "@/components/Icon";
import { Modal } from "@/components/Modal";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, ErrorState, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { Field, errorMessage, formatDate } from "@/features/hr/ui";
import {
  CYCLE_STATUS_TONE,
  createCycle,
  getCycles,
  getTemplates,
  updateCycle,
  type CycleInput,
  type CycleSummary,
  type ReviewTemplate,
} from "@/lib/performanceApi";

/** Checks a cycle draft the same way the server does. */
export function validateCycleDraft(c: CycleInput): string | null {
  if (!c.name.trim()) return "Give the cycle a name";
  if (!c.templateId) return "Choose a template";
  if (!c.periodStart || !c.periodEnd || !c.reviewDue) return "Fill in the review period and deadline";
  if (c.periodEnd < c.periodStart) return "The review period must end on or after its start";
  if (c.selfDue && c.selfDue > c.reviewDue) return "Self-assessments must be due on or before the review deadline";
  return null;
}

export function CyclesPanel() {
  const { authenticatedFetch } = useStaffSession();
  const [rows, setRows] = useState<CycleSummary[] | null>(null);
  const [error, setError] = useState("");
  const [creating, setCreating] = useState(false);

  const load = useCallback(async () => {
    setError("");
    try {
      setRows(await authenticatedFetch((s) => getCycles(s)));
    } catch (err) {
      setError(errorMessage(err, "Could not load review cycles"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => { void load(); }, [load]);

  return (
    <section className="panel grid gap-3">
      <div className="flex items-center justify-between gap-2">
        <p className="text-sm text-ink-soft">A cycle reviews a group of employees over one period, with one template and one deadline.</p>
        <button type="button" className="btn btn-primary btn-md" onClick={() => setCreating(true)}><Icon name="plus" size={16} /> New cycle</button>
      </div>
      {error ? <ErrorState message={error} onRetry={load} /> : null}
      {!rows ? <Skeleton className="h-32 w-full" /> : rows.length === 0 ? (
        <EmptyState compact icon="star" title="No review cycles" description="Create a cycle, add employees, then open it so evaluators can start." />
      ) : (
        <div className="overflow-x-auto">
          <table className="data-table">
            <thead><tr><th>Cycle</th><th>Period</th><th>Deadline</th><th className="num">Employees</th><th className="num">Finalised</th><th>Status</th></tr></thead>
            <tbody>
              {rows.map((c) => (
                <tr key={c.id}>
                  <td className="font-semibold">
                    <Link className="hover:underline" href={`/hr/performance/cycles/${c.id}`}>{c.name}</Link>
                    <p className="text-xs font-normal text-ink-muted">{c.templateName}</p>
                  </td>
                  <td className="text-sm">{formatDate(c.periodStart)} – {formatDate(c.periodEnd)}</td>
                  <td className="text-sm">{formatDate(c.reviewDue)}</td>
                  <td className="num tabular">{c.participants}</td>
                  <td className="num tabular">{c.finalised}</td>
                  <td><span className={`badge badge-dot ${CYCLE_STATUS_TONE[c.status]}`}>{humanize(c.status)}</span></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {creating ? <CycleModal onClose={() => setCreating(false)} onSaved={() => { setCreating(false); void load(); }} /> : null}
    </section>
  );
}

export function CycleModal({ cycle, onClose, onSaved }: { cycle?: CycleSummary; onClose: () => void; onSaved: () => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [templates, setTemplates] = useState<ReviewTemplate[]>([]);
  const [draft, setDraft] = useState<CycleInput>({
    name: cycle?.name ?? "", templateId: cycle?.templateId ?? "", periodStart: cycle?.periodStart ?? "", periodEnd: cycle?.periodEnd ?? "",
    selfDue: cycle?.selfDue ?? "", reviewDue: cycle?.reviewDue ?? "", selfAssessment: cycle?.selfAssessment ?? true, peerReviews: cycle?.peerReviews ?? false,
  });
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    authenticatedFetch((s) => getTemplates(s)).then((list) => {
      const usable = list.filter((t) => t.active || t.id === cycle?.templateId);
      setTemplates(usable);
      setDraft((d) => (d.templateId ? d : { ...d, templateId: usable[0]?.id ?? "" }));
    }).catch((err) => setError(errorMessage(err, "Could not load templates")));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function submit(e: FormEvent) {
    e.preventDefault();
    const problem = validateCycleDraft(draft);
    if (problem) { setError(problem); return; }
    setBusy(true);
    setError("");
    const body = { ...draft, name: draft.name.trim(), selfDue: draft.selfDue || null };
    try {
      await authenticatedFetch((s) => (cycle ? updateCycle(s, cycle.id, body) : createCycle(s, body)));
      onSaved();
    } catch (err) {
      setError(errorMessage(err, "Could not save the cycle"));
    } finally {
      setBusy(false);
    }
  }

  const set = <K extends keyof CycleInput>(key: K, value: CycleInput[K]) => setDraft((d) => ({ ...d, [key]: value }));

  return (
    <Modal open title={cycle ? "Edit review cycle" : "New review cycle"} onClose={onClose}
      footer={(
        <div className="flex w-full justify-end gap-2">
          <button type="button" className="btn btn-ghost btn-md" onClick={onClose}>Cancel</button>
          <button type="submit" form="cycle-form" className="btn btn-primary btn-md" disabled={busy}>Save</button>
        </div>
      )}>
      <form id="cycle-form" className="grid gap-3" onSubmit={submit}>
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        {templates.length === 0 ? <p className="alert alert-info">Create a template first (Templates tab).</p> : null}
        <Field label="Name"><input className="input" value={draft.name} maxLength={160} placeholder="e.g. H2 2026 reviews" onChange={(e) => set("name", e.target.value)} /></Field>
        <Field label="Template">
          <select className="select" value={draft.templateId} disabled={cycle?.status === "OPEN"} onChange={(e) => set("templateId", e.target.value)}>
            {templates.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}
          </select>
        </Field>
        <div className="grid grid-cols-2 gap-3">
          <Field label="Period from"><input type="date" className="input" value={draft.periodStart} onChange={(e) => set("periodStart", e.target.value)} /></Field>
          <Field label="Period to"><input type="date" className="input" value={draft.periodEnd} onChange={(e) => set("periodEnd", e.target.value)} /></Field>
          <Field label="Self-assessments due (optional)"><input type="date" className="input" value={draft.selfDue ?? ""} onChange={(e) => set("selfDue", e.target.value)} /></Field>
          <Field label="Reviews due"><input type="date" className="input" value={draft.reviewDue} onChange={(e) => set("reviewDue", e.target.value)} /></Field>
        </div>
        <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={draft.selfAssessment} onChange={(e) => set("selfAssessment", e.target.checked)} /> Employees complete a self-assessment</label>
        <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={draft.peerReviews} onChange={(e) => set("peerReviews", e.target.checked)} /> Allow peer reviews</label>
      </form>
    </Modal>
  );
}
