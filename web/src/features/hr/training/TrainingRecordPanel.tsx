"use client";

import { useEffect, useState, type ReactNode } from "react";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, StatCard, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { errorMessage, formatDate } from "@/features/hr/ui";
import { formatMoney } from "@/lib/brand";
import { ENROLLMENT_STATUS_TONE, getEmployeeTraining, type Enrollment, type TrainingRecord } from "@/lib/trainingApi";

/** An employee's training record (employee page, Training tab). */
export function TrainingRecordPanel({ employeeId }: { employeeId: string }) {
  const { authenticatedFetch } = useStaffSession();
  const [record, setRecord] = useState<TrainingRecord | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    authenticatedFetch((s) => getEmployeeTraining(s, employeeId)).then(setRecord)
      .catch((err) => setError(errorMessage(err, "Could not load the training record")));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [employeeId]);

  if (error) return <p className="alert alert-danger" role="alert">{error}</p>;
  if (!record) return <Skeleton className="h-24 w-full" />;
  return <TrainingRecordView record={record} />;
}

export function TrainingRecordView({ record, actions }: { record: TrainingRecord; actions?: (e: Enrollment) => ReactNode }) {
  return (
    <div className="grid gap-4">
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <StatCard label="Completed" value={record.completed} icon="check" tone="sage" />
        <StatCard label="In progress / upcoming" value={`${record.ongoing} / ${record.upcoming}`} icon="calendar" tone="info" />
        <StatCard label="Training hours" value={record.totalHours.toFixed(1)} icon="clock" />
        {record.totalCost != null ? <StatCard label="Training spend" value={formatMoney(record.totalCost)} icon="cash" tone="gold" />
          : <StatCard label="Failed / incomplete" value={record.failedOrIncomplete} icon="alert" tone={record.failedOrIncomplete > 0 ? "danger" : "neutral"} />}
      </div>
      {record.enrollments.length === 0 ? <EmptyState compact icon="book" title="No training yet" /> : (
        <div className="overflow-x-auto">
          <table className="data-table">
            <thead><tr><th>Course</th><th>Dates</th><th className="num">Hours</th><th className="num">Score</th><th>Certificate</th><th>Status</th>{actions ? <th /> : null}</tr></thead>
            <tbody>
              {record.enrollments.map((e) => (
                <tr key={e.id} data-record-id={e.courseId}>
                  <td className="font-semibold">{e.courseTitle}<p className="text-xs font-normal text-ink-muted">{humanize(e.source)}</p></td>
                  <td className="text-sm">{e.startDate ? formatDate(e.startDate) : "—"}{e.completedOn ? <p className="text-xs text-ink-muted">Result {formatDate(e.completedOn)}</p> : null}</td>
                  <td className="num tabular">{e.trainingHours.toFixed(1)}</td>
                  <td className="num tabular">{e.assessmentScore ?? "—"}</td>
                  <td className="text-sm">{e.certificateExpiresOn ? `Valid to ${formatDate(e.certificateExpiresOn)}` : e.certificateDocumentId ? "On file" : "—"}</td>
                  <td><span className={`badge badge-dot ${ENROLLMENT_STATUS_TONE[e.status]}`}>{humanize(e.status)}</span></td>
                  {actions ? <td className="text-right">{actions(e)}</td> : null}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
