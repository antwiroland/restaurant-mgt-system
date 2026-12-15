"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, ErrorState, PageHeader } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { errorMessage, formatDate, formatDateTime } from "@/features/hr/ui";
import { KIND_LABEL, getMyEvaluations, getMyReviews, type Assignment, type ReviewDetail } from "@/lib/performanceApi";

/** Evaluations the signed-in user must complete, and their own reviews once HR has released them. */
export default function MyReviewsPage() {
  const { authenticatedFetch } = useStaffSession();
  const [assignments, setAssignments] = useState<Assignment[] | null>(null);
  const [reviews, setReviews] = useState<ReviewDetail[] | null>(null);
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    setError("");
    try {
      const [a, r] = await Promise.all([authenticatedFetch((s) => getMyEvaluations(s)), authenticatedFetch((s) => getMyReviews(s))]);
      setAssignments(a);
      setReviews(r);
    } catch (err) {
      setError(errorMessage(err, "Could not load your reviews"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => { void load(); }, [load]);

  if (error) return <ErrorState message={error} onRetry={load} />;
  const pending = assignments?.filter((a) => a.status === "PENDING") ?? [];
  const done = assignments?.filter((a) => a.status === "SUBMITTED") ?? [];

  return (
    <div className="grid gap-5">
      <PageHeader eyebrow="Human Resources" title="My reviews" icon="star" description="Evaluations you need to complete, and your own performance reviews." />

      <section className="panel grid gap-3">
        <h2 className="heading-md">To complete</h2>
        {!assignments ? <Skeleton className="h-24 w-full" /> : pending.length === 0 ? (
          <EmptyState compact icon="checkCircle" title="Nothing to complete" description="You have no open evaluations." />
        ) : (
          <ul className="grid gap-2">
            {pending.map((a) => (
              <li key={a.evaluationId}>
                <Link href={`/hr/my-reviews/evaluations/${a.evaluationId}`} className="card card-interactive flex flex-wrap items-center justify-between gap-2 p-3">
                  <span>
                    <span className="font-semibold">{a.kind === "SELF" ? "Your self-assessment" : a.employeeName}</span>
                    <span className="ml-2 text-sm text-ink-soft">{KIND_LABEL[a.kind]} · {a.cycleName}</span>
                  </span>
                  <span className={`badge ${a.overdue ? "badge-danger" : "badge-warning"}`}>{a.overdue ? "Overdue" : "Due"} {formatDate(a.dueDate)}</span>
                </Link>
              </li>
            ))}
          </ul>
        )}
        {done.length > 0 ? (
          <details className="text-sm">
            <summary className="cursor-pointer text-ink-soft">Submitted ({done.length})</summary>
            <ul className="mt-2 grid gap-1">
              {done.map((a) => (
                <li key={a.evaluationId}>
                  <Link className="hover:underline" href={`/hr/my-reviews/evaluations/${a.evaluationId}`}>
                    {a.kind === "SELF" ? "Self-assessment" : a.employeeName} · {a.cycleName} · {a.weightedScore?.toFixed(2)} · {formatDateTime(a.submittedAt)}
                  </Link>
                </li>
              ))}
            </ul>
          </details>
        ) : null}
      </section>

      <section className="grid gap-3">
        <h2 className="heading-md">My performance reviews</h2>
        {!reviews ? <Skeleton className="h-24 w-full" /> : reviews.length === 0 ? (
          <EmptyState compact icon="star" title="No reviews shared yet" description="Reviews appear here once HR releases them." />
        ) : reviews.map((r) => (
          <article key={r.id} data-record-id={r.id} className="panel grid gap-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <p className="font-semibold">{r.cycleName}</p>
                <p className="text-sm text-ink-soft">{formatDate(r.periodStart)} – {formatDate(r.periodEnd)} · shared {formatDate(r.releasedAt)}</p>
              </div>
              {r.overallScore != null ? <span className="badge badge-gold">{r.overallScore.toFixed(2)} / {r.scaleMax} · {r.ratingLabel}</span> : null}
            </div>
            {r.recommendations ? <p className="text-sm"><span className="font-semibold">Recommendations: </span>{r.recommendations}</p> : null}
            {r.developmentObjectives ? <p className="text-sm"><span className="font-semibold">Development objectives: </span>{r.developmentObjectives}</p> : null}
            {r.evaluations.map((e) => (
              <div key={e.id} className="card grid gap-1 p-3 text-sm">
                <p className="font-semibold">{KIND_LABEL[e.kind]} · {e.evaluatorName} {e.weightedScore != null ? <span className="tabular text-ink-soft">({e.weightedScore.toFixed(2)})</span> : null}</p>
                <ul className="grid gap-0.5">
                  {r.criteria.map((c) => <li key={c.id} className="flex justify-between"><span>{c.name}</span><span className="tabular">{e.ratings.find((x) => x.criterionId === c.id)?.rating ?? "—"}</span></li>)}
                </ul>
                {e.strengths ? <p><span className="font-semibold">Strengths: </span>{e.strengths}</p> : null}
                {e.improvements ? <p><span className="font-semibold">To improve: </span>{e.improvements}</p> : null}
                {e.comments ? <p><span className="font-semibold">Comments: </span>{e.comments}</p> : null}
              </div>
            ))}
          </article>
        ))}
      </section>
    </div>
  );
}
