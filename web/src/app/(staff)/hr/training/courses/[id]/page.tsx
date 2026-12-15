"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { Icon } from "@/components/Icon";
import { Modal } from "@/components/Modal";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, ErrorState, PageHeader, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { CourseModal } from "@/features/hr/training/CoursesPanel";
import { EnrollModal } from "@/features/hr/training/EnrollModal";
import { ResultModal } from "@/features/hr/training/ResultModal";
import { HrGuard, errorMessage, formatDate } from "@/features/hr/ui";
import { saveDownloadedFile } from "@/lib/apiClient";
import { formatMoney } from "@/lib/brand";
import { downloadDocument } from "@/lib/hrApi";
import {
  COURSE_STATUS_TONE,
  ENROLLMENT_STATUS_TONE,
  decideEnrollment,
  getCourse,
  nextCourseStatuses,
  setCourseStatus,
  type CourseDetail,
  type CourseStatus,
  type Enrollment,
} from "@/lib/trainingApi";

export default function CoursePage() {
  return (
    <HrGuard anyOf={["hr.training.manage"]}>
      <Course />
    </HrGuard>
  );
}

const STATUS_ACTION: Record<CourseStatus, string> = {
  PLANNED: "Back to planned", OPEN: "Open for requests", IN_PROGRESS: "Start course", COMPLETED: "Mark completed", CANCELLED: "Cancel course",
};
const HAS_PLACE = ["ENROLLED", "COMPLETED", "FAILED", "INCOMPLETE"];

function Course() {
  const { id } = useParams<{ id: string }>();
  const { authenticatedFetch } = useStaffSession();
  const [detail, setDetail] = useState<CourseDetail | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [editing, setEditing] = useState(false);
  const [enrolling, setEnrolling] = useState(false);
  const [confirm, setConfirm] = useState<CourseStatus | null>(null);
  const [resultFor, setResultFor] = useState<Enrollment | null>(null);
  const [deciding, setDeciding] = useState<{ e: Enrollment; approve: boolean } | null>(null);

  const load = useCallback(async () => {
    setError("");
    try {
      setDetail(await authenticatedFetch((s) => getCourse(s, id)));
    } catch (err) {
      setError(errorMessage(err, "Could not load the course"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);

  useEffect(() => { void load(); }, [load]);

  async function changeStatus(target: CourseStatus) {
    setBusy(true);
    setError("");
    try {
      setDetail(await authenticatedFetch((s) => setCourseStatus(s, id, target)));
      setNotice(`Course is now ${humanize(target).toLowerCase()}.`);
    } catch (err) {
      setError(errorMessage(err, "Could not change the course"));
    } finally {
      setBusy(false);
      setConfirm(null);
    }
  }

  async function certificate(e: Enrollment) {
    const documentId = e.certificateDocumentId;
    if (!documentId) return;
    try {
      saveDownloadedFile(await authenticatedFetch((s) => downloadDocument(s, documentId, "certificate")));
    } catch (err) {
      setError(errorMessage(err, "Could not download the certificate"));
    }
  }

  if (!detail) return error ? <ErrorState message={error} onRetry={load} /> : <Skeleton className="h-64 w-full" />;
  const c = detail.course;
  const active = c.status !== "COMPLETED" && c.status !== "CANCELLED";
  const requests = detail.enrollments.filter((e) => e.status === "REQUESTED");
  const participants = detail.enrollments.filter((e) => e.status !== "REQUESTED");
  const dates = c.startDate ? `${formatDate(c.startDate)}${c.endDate && c.endDate !== c.startDate ? ` – ${formatDate(c.endDate)}` : ""}` : "Not scheduled";

  return (
    <div className="grid gap-5">
      <Link href="/hr/training" className="btn btn-ghost btn-sm w-fit"><Icon name="arrowLeft" size={16} /> Training</Link>
      <PageHeader eyebrow={c.category ?? "Course"} title={c.title} icon="book"
        description={[dates, humanize(c.delivery), c.provider, c.trainer ? `Trainer: ${c.trainer}` : null, c.location, c.branchName ?? "All branches"].filter(Boolean).join(" · ")}
        actions={(
          <div className="flex flex-wrap gap-2">
            <span className={`badge badge-dot ${COURSE_STATUS_TONE[c.status]} self-center`}>{humanize(c.status)}</span>
            {active ? <button type="button" className="btn btn-secondary btn-md" onClick={() => setEditing(true)}><Icon name="edit" size={16} /> Edit</button> : null}
            {active ? <button type="button" className="btn btn-secondary btn-md" onClick={() => setEnrolling(true)}><Icon name="plus" size={16} /> Assign employees</button> : null}
            {nextCourseStatuses(c.status).map((s) => (
              <button key={s} type="button" disabled={busy} className={`btn btn-md ${s === "CANCELLED" || s === "PLANNED" ? "btn-ghost" : "btn-primary"}`} onClick={() => setConfirm(s)}>{STATUS_ACTION[s]}</button>
            ))}
          </div>
        )} />
      {notice ? <p className="alert alert-info" role="status">{notice}</p> : null}
      {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}

      <section className="panel grid gap-3 sm:grid-cols-4">
        <div><p className="text-xs text-ink-muted">Places</p><p className="font-semibold tabular">{c.participants}{c.maxParticipants ? ` of ${c.maxParticipants}` : " (no limit)"}</p></div>
        <div><p className="text-xs text-ink-muted">Duration</p><p className="font-semibold tabular">{c.durationHours} h</p></div>
        <div><p className="text-xs text-ink-muted">Cost per participant</p><p className="font-semibold tabular">{formatMoney(c.costPerParticipant)}</p></div>
        <div><p className="text-xs text-ink-muted">Certificate</p><p className="font-semibold">{detail.certificateValidMonths ? `Valid ${detail.certificateValidMonths} months` : "Does not expire"}</p></div>
        {detail.description ? <p className="text-sm sm:col-span-4">{detail.description}</p> : null}
        {detail.prerequisiteCourseTitle || detail.prerequisites ? (
          <p className="text-sm sm:col-span-4"><strong>Prerequisites:</strong> {[detail.prerequisiteCourseTitle ? `complete ${detail.prerequisiteCourseTitle}` : null, detail.prerequisites].filter(Boolean).join("; ")}</p>
        ) : null}
      </section>

      {requests.length > 0 ? (
        <section className="panel grid gap-2">
          <h2 className="heading-md">Requests</h2>
          <div className="overflow-x-auto">
            <table className="data-table">
              <thead><tr><th>Employee</th><th>Reason</th><th>Requested</th><th /></tr></thead>
              <tbody>
                {requests.map((e) => (
                  <tr key={e.id} data-record-id={e.id}>
                    <td className="font-semibold">{e.employeeName}</td>
                    <td className="max-w-md text-sm">{e.requestReason ?? "—"}</td>
                    <td className="text-sm">{formatDate(e.createdAt)}</td>
                    <td className="whitespace-nowrap text-right">
                      {active ? (
                        <div className="flex justify-end gap-1">
                          <button type="button" className="btn btn-primary btn-sm" onClick={() => setDeciding({ e, approve: true })}>Approve</button>
                          <button type="button" className="btn btn-ghost btn-sm" onClick={() => setDeciding({ e, approve: false })}>Reject</button>
                        </div>
                      ) : null}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      ) : null}

      <section className="panel grid gap-2">
        <h2 className="heading-md">Participants</h2>
        {participants.length === 0 ? <EmptyState compact icon="users" title="Nobody on this course yet" description="Assign employees, or open the course so staff can request a place." /> : (
          <div className="overflow-x-auto">
            <table className="data-table">
              <thead><tr><th>Employee</th><th>How</th><th className="num">Hours</th><th className="num">Score</th><th>Certificate</th><th>Status</th><th /></tr></thead>
              <tbody>
                {participants.map((e) => (
                  <tr key={e.id} data-record-id={e.id}>
                    <td className="font-semibold">{e.employeeName}{e.decisionNote ? <p className="text-xs font-normal text-ink-muted">{e.decisionNote}</p> : null}</td>
                    <td className="text-sm">{humanize(e.source)}</td>
                    <td className="num tabular">{e.trainingHours.toFixed(1)}</td>
                    <td className="num tabular">{e.assessmentScore ?? "—"}</td>
                    <td className="text-sm">
                      {e.certificateDocumentId ? <button type="button" className="hover:underline" onClick={() => certificate(e)}>Download</button> : null}
                      {e.certificateExpiresOn ? <p className="text-xs text-ink-muted">Valid to {formatDate(e.certificateExpiresOn)}</p> : e.certificateDocumentId ? null : "—"}
                    </td>
                    <td><span className={`badge badge-dot ${ENROLLMENT_STATUS_TONE[e.status]}`}>{humanize(e.status)}</span></td>
                    <td className="text-right">
                      {HAS_PLACE.includes(e.status) && c.status !== "CANCELLED" ? (
                        <button type="button" className="btn btn-secondary btn-sm" onClick={() => setResultFor(e)}>Record result</button>
                      ) : null}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {editing ? <CourseModal detail={detail} onClose={() => setEditing(false)} onSaved={(d) => { setEditing(false); setDetail(d); setNotice("Course saved."); }} /> : null}
      {enrolling ? (
        <EnrollModal courseId={id} onClose={() => setEnrolling(false)}
          onDone={(r) => {
            setEnrolling(false);
            setDetail(r.course);
            setNotice(`${r.added} employee${r.added === 1 ? "" : "s"} assigned.${r.skipped.length ? ` Skipped: ${r.skipped.join("; ")}.` : ""}`);
          }} />
      ) : null}
      {resultFor ? <ResultModal enrollment={resultFor} onClose={() => setResultFor(null)} onSaved={() => { setResultFor(null); setNotice("Result saved."); void load(); }} /> : null}
      {deciding ? (
        <DecisionModal enrollment={deciding.e} approve={deciding.approve} onClose={() => setDeciding(null)}
          onDone={() => { setNotice(deciding.approve ? "Request approved." : "Request rejected."); setDeciding(null); void load(); }} />
      ) : null}
      {confirm ? (
        <Modal open title={STATUS_ACTION[confirm]} onClose={() => setConfirm(null)}
          footer={(
            <div className="flex w-full justify-end gap-2">
              <button type="button" className="btn btn-ghost btn-md" onClick={() => setConfirm(null)}>Back</button>
              <button type="button" className={`btn btn-md ${confirm === "CANCELLED" ? "btn-danger" : "btn-primary"}`} disabled={busy} onClick={() => changeStatus(confirm)}>{STATUS_ACTION[confirm]}</button>
            </div>
          )}>
          <p className="text-sm">
            {confirm === "CANCELLED" ? "Pending requests are rejected and everyone with a place is withdrawn and notified. This cannot be undone."
              : confirm === "COMPLETED" ? "Every participant needs a result (completed, failed or incomplete) first. The course then closes to changes."
              : confirm === "OPEN" ? "Staff will see the course in My Training and can request a place."
              : confirm === "IN_PROGRESS" ? "Participants can no longer withdraw themselves once the course has started."
              : "The course goes back to planned."}
          </p>
        </Modal>
      ) : null}
    </div>
  );
}

function DecisionModal({ enrollment, approve, onClose, onDone }: { enrollment: Enrollment; approve: boolean; onClose: () => void; onDone: () => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [note, setNote] = useState("");
  const [override, setOverride] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function submit() {
    setBusy(true);
    setError("");
    try {
      await authenticatedFetch((s) => decideEnrollment(s, enrollment.id, { approve, note: note || undefined, overridePrerequisite: override }));
      onDone();
    } catch (err) {
      setError(errorMessage(err, "Could not record the decision"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open title={`${approve ? "Approve" : "Reject"} ${enrollment.employeeName}`} onClose={onClose}
      footer={(
        <div className="flex w-full justify-end gap-2">
          <button type="button" className="btn btn-ghost btn-md" onClick={onClose}>Cancel</button>
          <button type="button" className={`btn btn-md ${approve ? "btn-primary" : "btn-danger"}`} disabled={busy} onClick={submit}>{approve ? "Approve" : "Reject"}</button>
        </div>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <label className="field"><span className="field-label">Note to the employee (optional)</span>
          <textarea className="textarea" rows={2} maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} />
        </label>
        {approve ? <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={override} onChange={(e) => setOverride(e.target.checked)} /> Approve even if the required course has not been completed</label> : null}
      </div>
    </Modal>
  );
}
