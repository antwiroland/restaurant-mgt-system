"use client";

import { useState, type FormEvent } from "react";
import { Modal } from "@/components/Modal";
import { useStaffSession } from "@/components/SessionProvider";
import { Field, errorMessage } from "@/features/hr/ui";
import { recordAttendance, recordResult, uploadCertificate, type Enrollment, type EnrollmentStatus } from "@/lib/trainingApi";

export type ResultDraft = { hours: string; status: EnrollmentStatus; completedOn: string; score: string; expiresOn: string; note: string };

/** Checks a result before it is sent (the server applies the same rules). */
export function validateResult(d: ResultDraft, today: string, hasFile = false): string | null {
  if (d.hours.trim() !== "" && (!Number.isFinite(Number(d.hours)) || Number(d.hours) < 0)) return "Hours attended cannot be negative";
  if (d.completedOn && d.completedOn > today) return "The result date cannot be in the future";
  if (d.score.trim() !== "" && (!Number.isFinite(Number(d.score)) || Number(d.score) < 0 || Number(d.score) > 1000)) return "The score must be between 0 and 1000";
  if (hasFile && d.status !== "COMPLETED") return "A certificate can only be added to a completed course";
  return null;
}

/** Attendance, result and certificate for one participant. */
export function ResultModal({ enrollment, onClose, onSaved }: { enrollment: Enrollment; onClose: () => void; onSaved: (e: Enrollment) => void }) {
  const { authenticatedFetch } = useStaffSession();
  const recorded = enrollment.status === "COMPLETED" || enrollment.status === "FAILED" || enrollment.status === "INCOMPLETE";
  const [draft, setDraft] = useState<ResultDraft>({
    hours: enrollment.hoursAttended != null ? String(enrollment.hoursAttended) : "",
    status: recorded ? enrollment.status : "COMPLETED",
    completedOn: enrollment.completedOn ?? "",
    score: enrollment.assessmentScore != null ? String(enrollment.assessmentScore) : "",
    expiresOn: enrollment.certificateExpiresOn ?? "",
    note: enrollment.resultNote ?? "",
  });
  const [file, setFile] = useState<File | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const set = (k: keyof ResultDraft, v: string) => setDraft((d) => ({ ...d, [k]: v }));

  async function submit(e: FormEvent) {
    e.preventDefault();
    const problem = validateResult(draft, new Date().toISOString().slice(0, 10), file !== null);
    if (problem) { setError(problem); return; }
    setBusy(true);
    setError("");
    try {
      let saved = enrollment;
      if (draft.hours.trim() !== "") saved = await authenticatedFetch((s) => recordAttendance(s, enrollment.id, Number(draft.hours)));
      saved = await authenticatedFetch((s) => recordResult(s, enrollment.id, {
        status: draft.status, completedOn: draft.completedOn || null,
        assessmentScore: draft.score.trim() === "" ? null : Number(draft.score),
        certificateExpiresOn: draft.expiresOn || null, note: draft.note || undefined,
      }));
      if (file) saved = await authenticatedFetch((s) => uploadCertificate(s, enrollment.id, file, draft.expiresOn || undefined));
      onSaved(saved);
    } catch (err) {
      setError(errorMessage(err, "Could not save the result"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open title={`Result: ${enrollment.employeeName}`} onClose={onClose}
      footer={(
        <div className="flex w-full justify-end gap-2">
          <button type="button" className="btn btn-ghost btn-md" onClick={onClose}>Cancel</button>
          <button type="submit" form="result-form" className="btn btn-primary btn-md" disabled={busy}>Save</button>
        </div>
      )}>
      <form id="result-form" className="grid gap-3" onSubmit={submit}>
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <div className="grid grid-cols-2 gap-3">
          <Field label="Hours attended" hint="Blank uses the course duration"><input type="number" min={0} step="0.5" className="input" value={draft.hours} onChange={(e) => set("hours", e.target.value)} /></Field>
          <Field label="Result">
            <select className="select" value={draft.status} onChange={(e) => set("status", e.target.value)}>
              <option value="COMPLETED">Completed</option>
              <option value="FAILED">Failed</option>
              <option value="INCOMPLETE">Incomplete</option>
            </select>
          </Field>
          <Field label="Result date" hint="Blank uses the course end date"><input type="date" className="input" value={draft.completedOn} onChange={(e) => set("completedOn", e.target.value)} /></Field>
          <Field label="Assessment score"><input type="number" min={0} step="0.01" className="input" value={draft.score} onChange={(e) => set("score", e.target.value)} /></Field>
        </div>
        {draft.status === "COMPLETED" ? (
          <div className="grid grid-cols-2 gap-3">
            <Field label="Certificate expires" hint="Blank uses the course validity"><input type="date" className="input" value={draft.expiresOn} onChange={(e) => set("expiresOn", e.target.value)} /></Field>
            <Field label="Certificate file (PDF, PNG, JPEG, DOCX)"><input type="file" className="input" accept=".pdf,.png,.jpg,.jpeg,.docx" onChange={(e) => setFile(e.target.files?.[0] ?? null)} /></Field>
          </div>
        ) : null}
        <Field label="Note"><textarea className="textarea" rows={2} maxLength={1000} value={draft.note} onChange={(e) => set("note", e.target.value)} /></Field>
      </form>
    </Modal>
  );
}
