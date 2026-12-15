"use client";

import { useCallback, useEffect, useState } from "react";
import { Modal } from "@/components/Modal";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, ErrorState, PageHeader, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { TrainingRecordView } from "@/features/hr/training/TrainingRecordPanel";
import { errorMessage, formatDate } from "@/features/hr/ui";
import {
  ENROLLMENT_STATUS_TONE,
  canWithdraw,
  getCatalog,
  getMyTraining,
  requestCourse,
  withdrawEnrollment,
  type CatalogEntry,
  type Enrollment,
  type TrainingRecord,
} from "@/lib/trainingApi";

/** The signed-in employee's training record, and courses they can ask to join. */
export default function MyTrainingPage() {
  const { authenticatedFetch } = useStaffSession();
  const [record, setRecord] = useState<TrainingRecord | null>(null);
  const [catalog, setCatalog] = useState<CatalogEntry[]>([]);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [requesting, setRequesting] = useState<CatalogEntry | null>(null);

  const load = useCallback(async () => {
    setError("");
    try {
      const [r, c] = await Promise.all([authenticatedFetch((s) => getMyTraining(s)), authenticatedFetch((s) => getCatalog(s))]);
      setRecord(r);
      setCatalog(c);
    } catch (err) {
      setError(errorMessage(err, "Could not load your training"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => { void load(); }, [load]);

  async function withdraw(e: Enrollment) {
    setError("");
    try {
      await authenticatedFetch((s) => withdrawEnrollment(s, e.id));
      setNotice(`Withdrawn from ${e.courseTitle}.`);
      void load();
    } catch (err) {
      setError(errorMessage(err, "Could not withdraw"));
    }
  }

  const available = catalog.filter((c) => !c.myStatus || c.myStatus === "WITHDRAWN" || c.myStatus === "REJECTED");

  return (
    <div className="grid gap-5">
      <PageHeader eyebrow="Human Resources" title="My training" icon="book" description="Your courses, results and certificates, and courses you can ask to join." />
      {notice ? <p className="alert alert-success" role="status">{notice}</p> : null}
      {error ? <ErrorState message={error} onRetry={load} /> : null}
      {!record ? (error ? null : <Skeleton className="h-48 w-full" />) : !record.employeeId ? (
        <EmptyState icon="book" title="No employee record" description="Your login is not linked to an employee record yet. Ask HR to link it." />
      ) : (
        <>
          <section className="panel grid gap-3">
            <h2 className="heading-md">My record</h2>
            <TrainingRecordView record={record}
              actions={(e) => (canWithdraw(e) ? <button type="button" className="btn btn-ghost btn-sm" onClick={() => withdraw(e)}>Withdraw</button> : null)} />
          </section>
          <section className="panel grid gap-3">
            <h2 className="heading-md">Courses you can join</h2>
            {available.length === 0 ? <EmptyState compact icon="book" title="No courses are taking requests" /> : (
              <ul className="grid gap-3 md:grid-cols-2">
                {available.map((c) => (
                  <li key={c.id} data-record-id={c.id} className="rounded-xl border border-line p-3">
                    <div className="flex items-start justify-between gap-2">
                      <div>
                        <p className="font-semibold">{c.title}</p>
                        <p className="text-xs text-ink-muted">{[c.category, humanize(c.delivery), c.provider, c.location].filter(Boolean).join(" · ")}</p>
                      </div>
                      {c.myStatus ? <span className={`badge ${ENROLLMENT_STATUS_TONE[c.myStatus]}`}>{humanize(c.myStatus)}</span> : null}
                    </div>
                    {c.description ? <p className="mt-2 text-sm">{c.description}</p> : null}
                    <p className="mt-2 text-sm text-ink-soft">
                      {c.startDate ? formatDate(c.startDate) : "Date to be set"} · {c.durationHours} h
                      {c.placesLeft != null ? ` · ${c.placesLeft} place${c.placesLeft === 1 ? "" : "s"} left` : ""}
                    </p>
                    {c.prerequisites ? <p className="text-xs text-ink-muted">Prerequisites: {c.prerequisites}</p> : null}
                    <button type="button" className="btn btn-primary btn-sm mt-2" disabled={c.placesLeft === 0} onClick={() => setRequesting(c)}>
                      {c.placesLeft === 0 ? "Full" : "Request a place"}
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </section>
        </>
      )}
      {requesting ? (
        <RequestModal course={requesting} onClose={() => setRequesting(null)}
          onDone={() => { setNotice(`Requested a place on ${requesting.title}. HR will let you know.`); setRequesting(null); void load(); }} />
      ) : null}
    </div>
  );
}

function RequestModal({ course, onClose, onDone }: { course: CatalogEntry; onClose: () => void; onDone: () => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [reason, setReason] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function submit() {
    setBusy(true);
    setError("");
    try {
      await authenticatedFetch((s) => requestCourse(s, course.id, reason.trim()));
      onDone();
    } catch (err) {
      setError(errorMessage(err, "Could not send the request"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open title={`Request: ${course.title}`} onClose={onClose}
      footer={(
        <div className="flex w-full justify-end gap-2">
          <button type="button" className="btn btn-ghost btn-md" onClick={onClose}>Cancel</button>
          <button type="button" className="btn btn-primary btn-md" disabled={busy} onClick={submit}>Send request</button>
        </div>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <label className="field"><span className="field-label">Why would this help you? (optional)</span>
          <textarea className="textarea" rows={3} maxLength={1000} value={reason} onChange={(e) => setReason(e.target.value)} />
        </label>
      </div>
    </Modal>
  );
}
