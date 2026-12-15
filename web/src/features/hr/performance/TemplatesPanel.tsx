"use client";

import { useCallback, useEffect, useState, type FormEvent } from "react";
import { Icon } from "@/components/Icon";
import { Modal } from "@/components/Modal";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, ErrorState } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { Field, errorMessage } from "@/features/hr/ui";
import { createTemplate, getTemplates, updateTemplate, type ReviewTemplate, type TemplateInput } from "@/lib/performanceApi";

type CriterionDraft = { name: string; description: string; weight: string };

/** Checks a template draft the same way the server does. */
export function validateTemplateDraft(name: string, scaleMin: number, scaleMax: number, criteria: CriterionDraft[]): string | null {
  if (!name.trim()) return "Give the template a name";
  if (!(scaleMax > scaleMin) || scaleMin < 0 || scaleMax > 10) return "The rating scale must run upwards, between 0 and 10";
  if (criteria.length === 0) return "Add at least one criterion";
  const names = new Set<string>();
  for (const c of criteria) {
    if (!c.name.trim()) return "Every criterion needs a name";
    const w = Number(c.weight);
    if (!Number.isFinite(w) || w <= 0) return `Give "${c.name.trim()}" a weight above 0`;
    const key = c.name.trim().toLowerCase();
    if (names.has(key)) return `Criterion names must be different: ${c.name.trim()}`;
    names.add(key);
  }
  return null;
}

export function TemplatesPanel() {
  const { authenticatedFetch } = useStaffSession();
  const [rows, setRows] = useState<ReviewTemplate[] | null>(null);
  const [error, setError] = useState("");
  const [editing, setEditing] = useState<ReviewTemplate | "new" | null>(null);

  const load = useCallback(async () => {
    setError("");
    try {
      setRows(await authenticatedFetch((s) => getTemplates(s)));
    } catch (err) {
      setError(errorMessage(err, "Could not load templates"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => { void load(); }, [load]);

  return (
    <section className="panel grid gap-3">
      <div className="flex items-center justify-between gap-2">
        <p className="text-sm text-ink-soft">Templates hold the criteria, their weights and the rating scale a cycle uses.</p>
        <button type="button" className="btn btn-primary btn-md" onClick={() => setEditing("new")}><Icon name="plus" size={16} /> New template</button>
      </div>
      {error ? <ErrorState message={error} onRetry={load} /> : null}
      {!rows ? <Skeleton className="h-32 w-full" /> : rows.length === 0 ? (
        <EmptyState compact icon="clipboard" title="No templates yet" description="Create one with the criteria you review staff on." />
      ) : (
        <div className="overflow-x-auto">
          <table className="data-table">
            <thead><tr><th>Template</th><th>Scale</th><th>Criteria (weight)</th><th>Status</th></tr></thead>
            <tbody>
              {rows.map((t) => (
                <tr key={t.id} className="cursor-pointer" onClick={() => setEditing(t)}>
                  <td className="font-semibold">{t.name}{t.description ? <p className="text-xs font-normal text-ink-muted">{t.description}</p> : null}</td>
                  <td className="tabular">{t.scaleMin}–{t.scaleMax}</td>
                  <td className="text-sm">{t.criteria.map((c) => `${c.name} (${c.weight})`).join(", ")}</td>
                  <td>
                    <span className={`badge ${t.active ? "badge-success" : "badge-neutral"}`}>{t.active ? "Active" : "Archived"}</span>
                    {t.inUse ? <span className="badge badge-info ml-1.5">In use</span> : null}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {editing ? (
        <TemplateModal template={editing === "new" ? null : editing} onClose={() => setEditing(null)} onSaved={() => { setEditing(null); void load(); }} />
      ) : null}
    </section>
  );
}

function TemplateModal({ template, onClose, onSaved }: { template: ReviewTemplate | null; onClose: () => void; onSaved: () => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [name, setName] = useState(template?.name ?? "");
  const [description, setDescription] = useState(template?.description ?? "");
  const [scaleMin, setScaleMin] = useState(String(template?.scaleMin ?? 1));
  const [scaleMax, setScaleMax] = useState(String(template?.scaleMax ?? 5));
  const [active, setActive] = useState(template?.active ?? true);
  const [criteria, setCriteria] = useState<CriterionDraft[]>(
    template?.criteria.map((c) => ({ name: c.name, description: c.description ?? "", weight: String(c.weight) }))
      ?? [{ name: "", description: "", weight: "1" }],
  );
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const locked = !!template?.inUse;

  function setCriterion(index: number, patch: Partial<CriterionDraft>) {
    setCriteria((list) => list.map((c, i) => (i === index ? { ...c, ...patch } : c)));
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    const problem = validateTemplateDraft(name, Number(scaleMin), Number(scaleMax), criteria);
    if (problem) { setError(problem); return; }
    const body: TemplateInput = {
      name: name.trim(), description: description.trim() || undefined, scaleMin: Number(scaleMin), scaleMax: Number(scaleMax), active,
      criteria: criteria.map((c) => ({ name: c.name.trim(), description: c.description.trim() || undefined, weight: Number(c.weight) })),
    };
    setBusy(true);
    setError("");
    try {
      await authenticatedFetch((s) => (template ? updateTemplate(s, template.id, body) : createTemplate(s, body)));
      onSaved();
    } catch (err) {
      setError(errorMessage(err, "Could not save the template"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open size="wide" title={template ? "Edit template" : "New template"} onClose={onClose}
      footer={(
        <div className="flex w-full justify-end gap-2">
          <button type="button" className="btn btn-ghost btn-md" onClick={onClose}>Cancel</button>
          <button type="submit" form="template-form" className="btn btn-primary btn-md" disabled={busy}>Save template</button>
        </div>
      )}>
      <form id="template-form" className="grid gap-3" onSubmit={submit}>
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        {locked ? <p className="alert alert-info">A review cycle uses this template, so its scale and criteria are fixed. You can rename or archive it.</p> : null}
        <div className="grid gap-3 sm:grid-cols-[1fr_100px_100px]">
          <Field label="Name"><input className="input" value={name} maxLength={120} onChange={(e) => setName(e.target.value)} /></Field>
          <Field label="Lowest rating"><input className="input tabular" inputMode="numeric" value={scaleMin} disabled={locked} onChange={(e) => setScaleMin(e.target.value.replace(/\D/g, ""))} /></Field>
          <Field label="Highest rating"><input className="input tabular" inputMode="numeric" value={scaleMax} disabled={locked} onChange={(e) => setScaleMax(e.target.value.replace(/\D/g, ""))} /></Field>
        </div>
        <Field label="Description (optional)"><input className="input" value={description} maxLength={1000} onChange={(e) => setDescription(e.target.value)} /></Field>
        <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={active} onChange={(e) => setActive(e.target.checked)} /> Active (can be used for new cycles)</label>
        <fieldset className="grid gap-2">
          <legend className="field-label mb-1">Criteria and weights</legend>
          {criteria.map((c, i) => (
            <div key={i} className="grid gap-2 sm:grid-cols-[1fr_1.4fr_90px_auto]">
              <input className="input" aria-label={`Criterion ${i + 1} name`} placeholder="e.g. Guest service" value={c.name} disabled={locked} maxLength={120}
                onChange={(e) => setCriterion(i, { name: e.target.value })} />
              <input className="input" aria-label={`Criterion ${i + 1} description`} placeholder="What good looks like (optional)" value={c.description} disabled={locked} maxLength={500}
                onChange={(e) => setCriterion(i, { description: e.target.value })} />
              <input className="input tabular" aria-label={`Criterion ${i + 1} weight`} inputMode="decimal" value={c.weight} disabled={locked}
                onChange={(e) => setCriterion(i, { weight: e.target.value.replace(/[^0-9.]/g, "") })} />
              <button type="button" className="btn btn-ghost btn-md" aria-label={`Remove criterion ${i + 1}`} disabled={locked || criteria.length === 1}
                onClick={() => setCriteria((list) => list.filter((_, j) => j !== i))}><Icon name="trash" size={16} /></button>
            </div>
          ))}
          {!locked ? (
            <button type="button" className="btn btn-secondary btn-sm w-fit" onClick={() => setCriteria((list) => [...list, { name: "", description: "", weight: "1" }])}>
              <Icon name="plus" size={14} /> Add criterion
            </button>
          ) : null}
          <p className="text-xs text-ink-muted">A criterion with weight 2 counts twice as much as one with weight 1.</p>
        </fieldset>
      </form>
    </Modal>
  );
}
