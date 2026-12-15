"use client";

import { useCallback, useEffect, useState } from "react";
import { Drawer } from "@/components/Drawer";
import { Icon } from "@/components/Icon";
import { Skeleton } from "@/components/Skeleton";
import { ErrorState, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { Field, errorMessage, formatDate, formatDateTime } from "@/features/hr/ui";
import {
  KIND_LABEL,
  REVIEW_STATUS_TONE,
  addEvaluator,
  finalizeReview,
  getEvaluatorCandidates,
  getReview,
  releaseReview,
  removeEvaluation,
  removeReview,
  type EvaluationKind,
  type EvaluatorCandidate,
  type ReviewDetail,
} from "@/lib/performanceApi";

type Props = { reviewId: string; peerReviews: boolean; cycleOpen: boolean; onClose: () => void; onChanged: () => void };

export function ReviewDrawer({ reviewId, peerReviews, cycleOpen, onClose, onChanged }: Props) {
  const { authenticatedFetch } = useStaffSession();
  const [review, setReview] = useState<ReviewDetail | null>(null);
  const [candidates, setCandidates] = useState<EvaluatorCandidate[]>([]);
  const [evaluatorId, setEvaluatorId] = useState("");
  const [kind, setKind] = useState<EvaluationKind>("SUPERVISOR");
  const [recommendations, setRecommendations] = useState("");
  const [objectives, setObjectives] = useState("");
  const [hrComments, setHrComments] = useState("");
  const [confirmRelease, setConfirmRelease] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    setError("");
    try {
      const r = await authenticatedFetch((s) => getReview(s, reviewId));
      setReview(r);
      setRecommendations(r.recommendations ?? "");
      setObjectives(r.developmentObjectives ?? "");
      setHrComments(r.hrComments ?? "");
    } catch (err) {
      setError(errorMessage(err, "Could not load the review"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [reviewId]);

  useEffect(() => { void load(); }, [load]);
  useEffect(() => {
    authenticatedFetch((s) => getEvaluatorCandidates(s)).then(setCandidates).catch(() => setCandidates([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function run(action: () => Promise<ReviewDetail | void>, fallback: string) {
    setBusy(true);
    setError("");
    try {
      const result = await action();
      if (result) setReview(result);
      onChanged();
    } catch (err) {
      setError(errorMessage(err, fallback));
    } finally {
      setBusy(false);
    }
  }

  const finished = review ? review.status === "REVIEWED" || review.status === "COMPLETED" : false;
  const scoreOf = (criterionId: string, ratings: { criterionId: string; rating: number }[]) => ratings.find((r) => r.criterionId === criterionId)?.rating;

  return (
    <Drawer open title={review ? `${review.employeeName} — ${review.cycleName}` : "Review"} onClose={onClose}>
      {error ? <p className="alert alert-danger mb-3" role="alert">{error}</p> : null}
      {!review ? (error ? <ErrorState message={error} onRetry={load} /> : <Skeleton className="h-64 w-full" />) : (
        <div className="grid gap-5">
          <div className="flex flex-wrap items-center gap-2">
            <span className={`badge badge-dot ${REVIEW_STATUS_TONE[review.status]}`}>{humanize(review.status)}</span>
            {review.overallScore != null ? <span className="badge badge-gold">Overall {review.overallScore.toFixed(2)} · {review.ratingLabel}</span> : null}
            <span className="text-xs text-ink-muted">Scale {review.scaleMin}–{review.scaleMax} · {formatDate(review.periodStart)} – {formatDate(review.periodEnd)}</span>
          </div>

          <section className="grid gap-3">
            <h3 className="heading-md">Evaluations</h3>
            {review.evaluations.length === 0 ? <p className="text-sm text-ink-soft">No evaluators yet. The employee has no reporting manager with a login: add one below.</p> : null}
            {review.evaluations.map((e) => (
              <article key={e.id} className="card grid gap-2 p-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <p className="font-semibold">{KIND_LABEL[e.kind]} · {e.evaluatorName}</p>
                  <div className="flex items-center gap-2">
                    {e.status === "SUBMITTED"
                      ? <span className="badge badge-success">Submitted {e.weightedScore != null ? e.weightedScore.toFixed(2) : ""}</span>
                      : <span className={`badge ${e.overdue ? "badge-danger" : "badge-warning"}`}>{e.overdue ? "Overdue" : "Pending"} · due {formatDate(e.dueDate)}</span>}
                    {e.status === "PENDING" && !finished ? (
                      <button type="button" className="btn btn-ghost btn-sm" aria-label={`Remove ${KIND_LABEL[e.kind]} evaluation`} disabled={busy}
                        onClick={() => run(() => authenticatedFetch((s) => removeEvaluation(s, e.id)), "Could not remove the evaluator")}>
                        <Icon name="trash" size={14} />
                      </button>
                    ) : null}
                  </div>
                </div>
                {e.status === "SUBMITTED" ? (
                  <>
                    <ul className="grid gap-1 text-sm">
                      {review.criteria.map((c) => (
                        <li key={c.id} className="flex justify-between gap-2"><span>{c.name} <span className="text-ink-muted">×{c.weight}</span></span><span className="tabular font-semibold">{scoreOf(c.id, e.ratings) ?? "—"}</span></li>
                      ))}
                    </ul>
                    {[["Strengths", e.strengths], ["To improve", e.improvements], ["Goals achieved", e.goalsAchieved], ["Challenges", e.challenges],
                      ["Training recommended", e.trainingRecommendations], ["Comments", e.comments]].filter(([, v]) => v).map(([label, value]) => (
                      <p key={label as string} className="text-sm"><span className="font-semibold">{label}: </span>{value}</p>
                    ))}
                    <p className="text-xs text-ink-muted">Submitted {formatDateTime(e.submittedAt)}</p>
                  </>
                ) : null}
              </article>
            ))}
            {!finished && cycleOpen !== undefined ? (
              <div className="grid gap-2 sm:grid-cols-[1fr_150px_auto] sm:items-end">
                <Field label="Add evaluator">
                  <select className="select" value={evaluatorId} onChange={(e) => setEvaluatorId(e.target.value)}>
                    <option value="">Choose a person…</option>
                    {candidates.map((c) => <option key={c.id} value={c.id}>{c.name} · {humanize(c.role)}{c.branchName ? ` · ${c.branchName}` : ""}</option>)}
                  </select>
                </Field>
                <Field label="As">
                  <select className="select" value={kind} onChange={(e) => setKind(e.target.value as EvaluationKind)}>
                    <option value="SUPERVISOR">Supervisor</option>
                    <option value="MANAGER">Manager</option>
                    {peerReviews ? <option value="PEER">Peer</option> : null}
                  </select>
                </Field>
                <button type="button" className="btn btn-secondary btn-md" disabled={busy || !evaluatorId}
                  onClick={() => run(async () => { const r = await authenticatedFetch((s) => addEvaluator(s, reviewId, { userId: evaluatorId, kind })); setEvaluatorId(""); return r; }, "Could not add the evaluator")}>
                  <Icon name="plus" size={14} /> Add
                </button>
              </div>
            ) : null}
          </section>

          <section className="grid gap-3">
            <h3 className="heading-md">HR outcome</h3>
            <p className="text-xs text-ink-muted">The overall score is the average of submitted manager and supervisor evaluations. Self and peer evaluations inform HR but do not count.</p>
            <Field label="Recommendations (shared with the employee)">
              <textarea className="input min-h-20" value={recommendations} maxLength={4000} disabled={review.status === "COMPLETED"} onChange={(e) => setRecommendations(e.target.value)} />
            </Field>
            <Field label="Development objectives (shared with the employee)">
              <textarea className="input min-h-20" value={objectives} maxLength={4000} disabled={review.status === "COMPLETED"} onChange={(e) => setObjectives(e.target.value)} />
            </Field>
            <Field label="HR notes (never shown to the employee)">
              <textarea className="input min-h-16" value={hrComments} maxLength={4000} disabled={review.status === "COMPLETED"} onChange={(e) => setHrComments(e.target.value)} />
            </Field>
            <div className="flex flex-wrap gap-2">
              {review.status !== "COMPLETED" ? (
                <button type="button" className="btn btn-primary btn-md" disabled={busy}
                  onClick={() => run(() => authenticatedFetch((s) => finalizeReview(s, reviewId, { recommendations, developmentObjectives: objectives, hrComments })), "Could not finalise the review")}>
                  <Icon name="check" size={16} /> {review.status === "REVIEWED" ? "Update outcome" : "Finalise review"}
                </button>
              ) : null}
              {review.status === "REVIEWED" ? (
                confirmRelease ? (
                  <span className="flex flex-wrap items-center gap-2 text-sm">
                    Share this review with {review.employeeName}?
                    <button type="button" className="btn btn-primary btn-sm" disabled={busy}
                      onClick={() => run(() => authenticatedFetch((s) => releaseReview(s, reviewId)), "Could not release the review")}>Yes, release</button>
                    <button type="button" className="btn btn-ghost btn-sm" onClick={() => setConfirmRelease(false)}>Cancel</button>
                  </span>
                ) : <button type="button" className="btn btn-secondary btn-md" onClick={() => setConfirmRelease(true)}>Release to employee</button>
              ) : null}
              {review.status === "COMPLETED" ? <p className="text-sm text-ink-soft">Released {formatDateTime(review.releasedAt)}.</p> : null}
              {review.status === "PENDING" ? (
                <button type="button" className="btn btn-ghost btn-md" disabled={busy}
                  onClick={() => run(async () => { await authenticatedFetch((s) => removeReview(s, reviewId)); onClose(); }, "Could not remove the employee from the cycle")}>
                  Remove from cycle
                </button>
              ) : null}
            </div>
          </section>
        </div>
      )}
    </Drawer>
  );
}
