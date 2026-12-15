"use client";

import Link from "next/link";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { Icon } from "@/components/Icon";
import { Modal } from "@/components/Modal";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, ErrorState, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { useHrAccess } from "@/features/hr/HrAccessContext";
import { Field, errorMessage, formatDate } from "@/features/hr/ui";
import { getBranches, type BranchRecord } from "@/lib/apiClient";
import { formatMoney } from "@/lib/brand";
import {
  COURSE_STATUS_TONE,
  createCourse,
  getCourses,
  updateCourse,
  validateCourseDraft,
  type CourseDetail,
  type CourseInput,
  type CourseStatus,
  type CourseSummary,
} from "@/lib/trainingApi";

export function CoursesPanel() {
  const { authenticatedFetch } = useStaffSession();
  const [status, setStatus] = useState<CourseStatus | "">("");
  const [rows, setRows] = useState<CourseSummary[] | null>(null);
  const [error, setError] = useState("");
  const [creating, setCreating] = useState(false);

  const load = useCallback(async () => {
    setError("");
    try {
      setRows(await authenticatedFetch((s) => getCourses(s, status || undefined)));
    } catch (err) {
      setError(errorMessage(err, "Could not load courses"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [status]);

  useEffect(() => { void load(); }, [load]);

  return (
    <section className="panel grid gap-3">
      <div className="flex flex-wrap items-end justify-between gap-2">
        <Field label="Status" className="w-48">
          <select className="select" value={status} onChange={(e) => setStatus(e.target.value as CourseStatus | "")}>
            <option value="">All</option>
            {(["PLANNED", "OPEN", "IN_PROGRESS", "COMPLETED", "CANCELLED"] as CourseStatus[]).map((s) => <option key={s} value={s}>{humanize(s)}</option>)}
          </select>
        </Field>
        <button type="button" className="btn btn-primary btn-md" onClick={() => setCreating(true)}><Icon name="plus" size={16} /> New course</button>
      </div>
      {error ? <ErrorState message={error} onRetry={load} /> : null}
      {!rows ? <Skeleton className="h-32 w-full" /> : rows.length === 0 ? (
        <EmptyState compact icon="book" title="No courses" description="Create a course, then assign employees or open it for requests." />
      ) : (
        <div className="overflow-x-auto">
          <table className="data-table">
            <thead><tr><th>Course</th><th>Dates</th><th>Branch</th><th className="num">Places</th><th className="num">Requests</th><th className="num">Cost / person</th><th>Status</th></tr></thead>
            <tbody>
              {rows.map((c) => (
                <tr key={c.id}>
                  <td className="font-semibold">
                    <Link className="hover:underline" href={`/hr/training/courses/${c.id}`}>{c.title}</Link>
                    <p className="text-xs font-normal text-ink-muted">{[c.category, humanize(c.delivery), c.provider].filter(Boolean).join(" · ")}</p>
                  </td>
                  <td className="text-sm">{c.startDate ? `${formatDate(c.startDate)}${c.endDate && c.endDate !== c.startDate ? ` – ${formatDate(c.endDate)}` : ""}` : "Not scheduled"}</td>
                  <td className="text-sm">{c.branchName ?? "All branches"}</td>
                  <td className="num tabular">{c.participants}{c.maxParticipants ? ` / ${c.maxParticipants}` : ""}</td>
                  <td className="num tabular">{c.pendingRequests > 0 ? <span className="badge badge-warning">{c.pendingRequests}</span> : 0}</td>
                  <td className="num tabular">{formatMoney(c.costPerParticipant)}</td>
                  <td><span className={`badge badge-dot ${COURSE_STATUS_TONE[c.status]}`}>{humanize(c.status)}</span></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {creating ? <CourseModal onClose={() => setCreating(false)} onSaved={() => { setCreating(false); void load(); }} /> : null}
    </section>
  );
}

const numOrNull = (v: string) => (v.trim() === "" ? null : Number(v));

export function CourseModal({ detail, onClose, onSaved }: { detail?: CourseDetail; onClose: () => void; onSaved: (d: CourseDetail) => void }) {
  const { authenticatedFetch } = useStaffSession();
  const { access } = useHrAccess();
  const c = detail?.course;
  const [branches, setBranches] = useState<BranchRecord[]>([]);
  const [courses, setCourses] = useState<CourseSummary[]>([]);
  const [draft, setDraft] = useState({
    title: c?.title ?? "", description: detail?.description ?? "", category: c?.category ?? "", delivery: c?.delivery ?? "INTERNAL",
    provider: c?.provider ?? "", trainer: c?.trainer ?? "", location: c?.location ?? "", startDate: c?.startDate ?? "", endDate: c?.endDate ?? "",
    durationHours: String(c?.durationHours ?? ""), costPerParticipant: String(c?.costPerParticipant ?? ""),
    maxParticipants: c?.maxParticipants != null ? String(c.maxParticipants) : "", prerequisites: detail?.prerequisites ?? "",
    prerequisiteCourseId: detail?.prerequisiteCourseId ?? "", certificateValidMonths: detail?.certificateValidMonths != null ? String(detail.certificateValidMonths) : "",
    branchId: c?.branchId ?? (access?.allBranches ? "" : access?.branchIds[0] ?? ""),
  });
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    authenticatedFetch((s) => getBranches(s)).then((list) => setBranches(list.filter((b) => b.active && (access?.allBranches || access?.branchIds.includes(b.id))))).catch(() => setBranches([]));
    authenticatedFetch((s) => getCourses(s)).then((list) => setCourses(list.filter((x) => x.id !== c?.id && x.status !== "CANCELLED"))).catch(() => setCourses([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const set = (key: keyof typeof draft, value: string) => setDraft((d) => ({ ...d, [key]: value }));

  async function submit(e: FormEvent) {
    e.preventDefault();
    const body: CourseInput = {
      title: draft.title.trim(), description: draft.description || null, category: draft.category || null,
      delivery: draft.delivery as CourseInput["delivery"], provider: draft.provider || null, trainer: draft.trainer || null,
      location: draft.location || null, startDate: draft.startDate || null, endDate: draft.endDate || null,
      durationHours: Number(draft.durationHours || 0), costPerParticipant: Number(draft.costPerParticipant || 0),
      maxParticipants: numOrNull(draft.maxParticipants), prerequisites: draft.prerequisites || null,
      prerequisiteCourseId: draft.prerequisiteCourseId || null, certificateValidMonths: numOrNull(draft.certificateValidMonths),
      branchId: draft.branchId || null,
    };
    const problem = validateCourseDraft(body);
    if (problem) { setError(problem); return; }
    setBusy(true);
    setError("");
    try {
      onSaved(await authenticatedFetch((s) => (c ? updateCourse(s, c.id, body) : createCourse(s, body))));
    } catch (err) {
      setError(errorMessage(err, "Could not save the course"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open size="wide" title={c ? "Edit course" : "New course"} onClose={onClose}
      footer={(
        <div className="flex w-full justify-end gap-2">
          <button type="button" className="btn btn-ghost btn-md" onClick={onClose}>Cancel</button>
          <button type="submit" form="course-form" className="btn btn-primary btn-md" disabled={busy}>Save</button>
        </div>
      )}>
      <form id="course-form" className="grid gap-3" onSubmit={submit}>
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <Field label="Title"><input className="input" value={draft.title} maxLength={160} placeholder="e.g. Food hygiene level 2" onChange={(e) => set("title", e.target.value)} /></Field>
        <Field label="Description"><textarea className="textarea" rows={3} value={draft.description} onChange={(e) => set("description", e.target.value)} /></Field>
        <div className="grid gap-3 sm:grid-cols-3">
          <Field label="Category"><input className="input" value={draft.category} maxLength={60} placeholder="e.g. Food safety" onChange={(e) => set("category", e.target.value)} /></Field>
          <Field label="Delivery">
            <select className="select" value={draft.delivery} onChange={(e) => set("delivery", e.target.value)}>
              <option value="INTERNAL">Internal</option>
              <option value="EXTERNAL">External</option>
            </select>
          </Field>
          <Field label="Branch">
            <select className="select" value={draft.branchId} onChange={(e) => set("branchId", e.target.value)}>
              {access?.allBranches ? <option value="">All branches</option> : null}
              {branches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
            </select>
          </Field>
          <Field label="Provider"><input className="input" value={draft.provider} maxLength={160} onChange={(e) => set("provider", e.target.value)} /></Field>
          <Field label="Trainer"><input className="input" value={draft.trainer} maxLength={160} onChange={(e) => set("trainer", e.target.value)} /></Field>
          <Field label="Location"><input className="input" value={draft.location} maxLength={255} onChange={(e) => set("location", e.target.value)} /></Field>
          <Field label="Starts"><input type="date" className="input" value={draft.startDate} onChange={(e) => set("startDate", e.target.value)} /></Field>
          <Field label="Ends"><input type="date" className="input" value={draft.endDate} onChange={(e) => set("endDate", e.target.value)} /></Field>
          <Field label="Duration (hours)"><input type="number" min={0} step="0.5" className="input" value={draft.durationHours} onChange={(e) => set("durationHours", e.target.value)} /></Field>
          <Field label="Cost per participant"><input type="number" min={0} step="0.01" className="input" value={draft.costPerParticipant} onChange={(e) => set("costPerParticipant", e.target.value)} /></Field>
          <Field label="Maximum participants"><input type="number" min={1} className="input" value={draft.maxParticipants} placeholder="No limit" onChange={(e) => set("maxParticipants", e.target.value)} /></Field>
          <Field label="Certificate valid (months)"><input type="number" min={1} className="input" value={draft.certificateValidMonths} placeholder="Does not expire" onChange={(e) => set("certificateValidMonths", e.target.value)} /></Field>
        </div>
        <Field label="Required course (must be completed first)">
          <select className="select" value={draft.prerequisiteCourseId} onChange={(e) => set("prerequisiteCourseId", e.target.value)}>
            <option value="">None</option>
            {courses.map((x) => <option key={x.id} value={x.id}>{x.title}</option>)}
          </select>
        </Field>
        <Field label="Other prerequisites"><textarea className="textarea" rows={2} value={draft.prerequisites} onChange={(e) => set("prerequisites", e.target.value)} /></Field>
      </form>
    </Modal>
  );
}
