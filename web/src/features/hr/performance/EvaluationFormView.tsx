"use client";

import { useState } from "react";
import { Icon } from "@/components/Icon";
import { Field, formatDate } from "@/features/hr/ui";
import { KIND_LABEL, previewScore, type EvaluationForm, type EvaluationInput } from "@/lib/performanceApi";

type Props = {
  form: EvaluationForm;
  onSave: (input: EvaluationInput) => Promise<void>;
};

const TEXT_FIELDS: { key: "strengths" | "improvements" | "goalsAchieved" | "challenges" | "trainingRecommendations" | "comments"; label: string }[] = [
  { key: "strengths", label: "Strengths" },
  { key: "improvements", label: "Areas to improve" },
  { key: "goalsAchieved", label: "Goals achieved" },
  { key: "challenges", label: "Challenges encountered" },
  { key: "trainingRecommendations", label: "Training recommendations" },
  { key: "comments", label: "General comments" },
];

/** The evaluation an evaluator fills in: one rating per criterion, written feedback, save as draft or submit. */
export function EvaluationFormView({ form, onSave }: Props) {
  const [ratings, setRatings] = useState<Record<string, number | undefined>>(
    Object.fromEntries(form.ratings.map((r) => [r.criterionId, r.rating])),
  );
  const [comments, setComments] = useState<Record<string, string>>(
    Object.fromEntries(form.ratings.map((r) => [r.criterionId, r.comment ?? ""])),
  );
  const [text, setText] = useState<Record<string, string>>({
    strengths: form.strengths ?? "", improvements: form.improvements ?? "", goalsAchieved: form.goalsAchieved ?? "",
    challenges: form.challenges ?? "", trainingRecommendations: form.trainingRecommendations ?? "", comments: form.comments ?? "",
  });
  const [confirming, setConfirming] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const readOnly = form.status === "SUBMITTED" || form.cycleStatus !== "OPEN";
  const scale = Array.from({ length: form.scaleMax - form.scaleMin + 1 }, (_, i) => form.scaleMin + i);
  const score = previewScore(form.criteria, ratings);
  const missing = form.criteria.filter((c) => ratings[c.id] === undefined).length;

  async function save(submit: boolean) {
    if (submit && missing > 0) {
      setError(`Rate every criterion before submitting (${missing} left)`);
      setConfirming(false);
      return;
    }
    setBusy(true);
    setError("");
    try {
      await onSave({
        ratings: form.criteria.filter((c) => ratings[c.id] !== undefined)
          .map((c) => ({ criterionId: c.id, rating: ratings[c.id] as number, comment: comments[c.id] || undefined })),
        ...Object.fromEntries(Object.entries(text).map(([k, v]) => [k, v.trim() || undefined])),
        submit,
        version: form.version,
      });
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not save the evaluation");
    } finally {
      setBusy(false);
      setConfirming(false);
    }
  }

  return (
    <div className="grid gap-5">
      <div className="flex flex-wrap items-center gap-2 text-sm">
        <span className="badge badge-info">{KIND_LABEL[form.kind]}</span>
        <span className="text-ink-soft">{form.cycleName} · {formatDate(form.periodStart)} – {formatDate(form.periodEnd)}{form.dueDate ? ` · due ${formatDate(form.dueDate)}` : ""}</span>
        {form.status === "SUBMITTED" ? <span className="badge badge-success">Submitted</span> : null}
        {form.cycleStatus !== "OPEN" && form.status !== "SUBMITTED" ? <span className="badge badge-neutral">Cycle {form.cycleStatus.toLowerCase()}</span> : null}
      </div>
      {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}

      <section className="panel grid gap-4">
        <div className="flex items-center justify-between gap-2">
          <h2 className="heading-md">Ratings</h2>
          <p className="text-sm">Weighted score: <strong className="tabular">{score === null ? "—" : score.toFixed(2)}</strong> <span className="text-ink-muted">/ {form.scaleMax}</span></p>
        </div>
        {form.criteria.map((c) => (
          <fieldset key={c.id} className="grid gap-2 border-b border-line pb-3 last:border-0">
            <legend className="font-semibold">{c.name} <span className="text-xs font-normal text-ink-muted">weight {c.weight}</span></legend>
            {c.description ? <p className="text-sm text-ink-soft">{c.description}</p> : null}
            <div className="flex flex-wrap gap-1.5" role="radiogroup" aria-label={`${c.name} rating`}>
              {scale.map((value) => (
                <button key={value} type="button" role="radio" aria-checked={ratings[c.id] === value} disabled={readOnly}
                  className={`btn btn-sm min-w-10 ${ratings[c.id] === value ? "btn-primary" : "btn-secondary"}`}
                  onClick={() => setRatings((r) => ({ ...r, [c.id]: value }))}>
                  {value}
                </button>
              ))}
            </div>
            <input className="input" aria-label={`${c.name} comment`} placeholder="Comment (optional)" maxLength={1000} disabled={readOnly}
              value={comments[c.id] ?? ""} onChange={(e) => setComments((m) => ({ ...m, [c.id]: e.target.value }))} />
          </fieldset>
        ))}
      </section>

      <section className="panel grid gap-3">
        <h2 className="heading-md">Feedback</h2>
        {TEXT_FIELDS.map((f) => (
          <Field key={f.key} label={f.label}>
            <textarea className="input min-h-20" maxLength={4000} disabled={readOnly} value={text[f.key]}
              onChange={(e) => setText((t) => ({ ...t, [f.key]: e.target.value }))} />
          </Field>
        ))}
      </section>

      {!readOnly ? (
        <div className="flex flex-wrap items-center gap-2">
          <button type="button" className="btn btn-secondary btn-md" disabled={busy} onClick={() => save(false)}>Save draft</button>
          {confirming ? (
            <span className="flex flex-wrap items-center gap-2 text-sm">
              Submit now? You cannot change it afterwards.
              <button type="button" className="btn btn-primary btn-sm" disabled={busy} onClick={() => save(true)}>Yes, submit</button>
              <button type="button" className="btn btn-ghost btn-sm" onClick={() => setConfirming(false)}>Cancel</button>
            </span>
          ) : (
            <button type="button" className="btn btn-primary btn-md" disabled={busy} onClick={() => setConfirming(true)}><Icon name="check" size={16} /> Submit evaluation</button>
          )}
        </div>
      ) : null}
    </div>
  );
}
