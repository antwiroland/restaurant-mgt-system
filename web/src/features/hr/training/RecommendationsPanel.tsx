"use client";

import { useCallback, useEffect, useState } from "react";
import { Modal } from "@/components/Modal";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, ErrorState, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { Field, errorMessage, formatDate } from "@/features/hr/ui";
import {
  assignRecommendation,
  dismissRecommendation,
  getCourses,
  getRecommendations,
  type CourseSummary,
  type Recommendation,
  type RecommendationStatus,
} from "@/lib/trainingApi";

const TONE: Record<RecommendationStatus, string> = { OPEN: "badge-warning", ASSIGNED: "badge-success", DISMISSED: "badge-neutral" };

/** Training needs raised in finalised performance reviews, for HR to turn into course places. */
export function RecommendationsPanel() {
  const { authenticatedFetch } = useStaffSession();
  const [status, setStatus] = useState<RecommendationStatus | "">("OPEN");
  const [rows, setRows] = useState<Recommendation[] | null>(null);
  const [error, setError] = useState("");
  const [assigning, setAssigning] = useState<Recommendation | null>(null);
  const [notice, setNotice] = useState("");

  const load = useCallback(async () => {
    setError("");
    try {
      setRows(await authenticatedFetch((s) => getRecommendations(s, status || undefined)));
    } catch (err) {
      setError(errorMessage(err, "Could not load recommendations"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [status]);

  useEffect(() => { void load(); }, [load]);

  async function dismiss(r: Recommendation) {
    setError("");
    try {
      await authenticatedFetch((s) => dismissRecommendation(s, r.id));
      setNotice("Recommendation dismissed.");
      void load();
    } catch (err) {
      setError(errorMessage(err, "Could not dismiss the recommendation"));
    }
  }

  return (
    <section className="panel grid gap-3">
      <div className="flex flex-wrap items-end justify-between gap-2">
        <p className="text-sm text-ink-soft">Training recommendations written by evaluators arrive here when a performance review is finalised.</p>
        <Field label="Show" className="w-44">
          <select className="select" value={status} onChange={(e) => setStatus(e.target.value as RecommendationStatus | "")}>
            <option value="OPEN">Open</option>
            <option value="ASSIGNED">Assigned</option>
            <option value="DISMISSED">Dismissed</option>
            <option value="">All</option>
          </select>
        </Field>
      </div>
      {notice ? <p className="alert alert-success" role="status">{notice}</p> : null}
      {error ? <ErrorState message={error} onRetry={load} /> : null}
      {!rows ? <Skeleton className="h-24 w-full" /> : rows.length === 0 ? (
        <EmptyState compact icon="clipboard" title="No recommendations" />
      ) : (
        <div className="overflow-x-auto">
          <table className="data-table">
            <thead><tr><th>Employee</th><th>Recommendation</th><th>Raised</th><th>Status</th><th /></tr></thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.id}>
                  <td className="font-semibold">{r.employeeName}</td>
                  <td className="max-w-md text-sm">{r.text}{r.courseTitle ? <p className="text-xs text-ink-muted">Assigned: {r.courseTitle}</p> : null}</td>
                  <td className="text-sm">{formatDate(r.createdAt)}</td>
                  <td><span className={`badge badge-dot ${TONE[r.status]}`}>{humanize(r.status)}</span></td>
                  <td className="whitespace-nowrap text-right">
                    {r.status === "OPEN" ? (
                      <div className="flex justify-end gap-1">
                        <button type="button" className="btn btn-primary btn-sm" onClick={() => setAssigning(r)}>Assign course</button>
                        <button type="button" className="btn btn-ghost btn-sm" onClick={() => dismiss(r)}>Dismiss</button>
                      </div>
                    ) : null}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {assigning ? (
        <AssignModal recommendation={assigning} onClose={() => setAssigning(null)}
          onDone={(title) => { setAssigning(null); setNotice(`${assigning.employeeName} now has a place on ${title}.`); void load(); }} />
      ) : null}
    </section>
  );
}

function AssignModal({ recommendation, onClose, onDone }: { recommendation: Recommendation; onClose: () => void; onDone: (title: string) => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [courses, setCourses] = useState<CourseSummary[]>([]);
  const [courseId, setCourseId] = useState("");
  const [override, setOverride] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    authenticatedFetch((s) => getCourses(s)).then((list) => {
      const usable = list.filter((c) => c.status !== "COMPLETED" && c.status !== "CANCELLED");
      setCourses(usable);
      setCourseId(usable[0]?.id ?? "");
    }).catch((err) => setError(errorMessage(err, "Could not load courses")));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function submit() {
    if (!courseId) { setError("Choose a course"); return; }
    setBusy(true);
    setError("");
    try {
      const r = await authenticatedFetch((s) => assignRecommendation(s, recommendation.id, { courseId, overridePrerequisite: override }));
      onDone(r.courseTitle ?? "the course");
    } catch (err) {
      setError(errorMessage(err, "Could not assign the course"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open title={`Assign training to ${recommendation.employeeName}`} onClose={onClose}
      footer={(
        <div className="flex w-full justify-end gap-2">
          <button type="button" className="btn btn-ghost btn-md" onClick={onClose}>Cancel</button>
          <button type="button" className="btn btn-primary btn-md" disabled={busy || !courseId} onClick={submit}>Assign</button>
        </div>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <p className="rounded-md bg-sunken p-3 text-sm">{recommendation.text}</p>
        {courses.length === 0 ? <p className="alert alert-info">There is no planned or open course. Create one in the Courses tab first.</p> : (
          <Field label="Course">
            <select className="select" value={courseId} onChange={(e) => setCourseId(e.target.value)}>
              {courses.map((c) => <option key={c.id} value={c.id}>{c.title}{c.startDate ? ` (${formatDate(c.startDate)})` : ""}</option>)}
            </select>
          </Field>
        )}
        <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={override} onChange={(e) => setOverride(e.target.checked)} /> Assign even if the required course has not been completed</label>
      </div>
    </Modal>
  );
}
