"use client";

import { useCallback, useEffect, useState } from "react";
import { Icon } from "@/components/Icon";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, ErrorState, StatCard } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { Field, errorMessage, formatDate } from "@/features/hr/ui";
import { saveDownloadedFile } from "@/lib/apiClient";
import { formatMoney } from "@/lib/brand";
import { exportTraining, getTrainingDashboard, type CertificateAlert, type GroupStat, type TrainingDashboard } from "@/lib/trainingApi";

const pct = (v?: number | null) => (v == null ? "—" : `${v.toFixed(1)}%`);

export function TrainingOverview() {
  const { authenticatedFetch } = useStaffSession();
  const [from, setFrom] = useState("");
  const [to, setTo] = useState("");
  const [data, setData] = useState<TrainingDashboard | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    setError("");
    try {
      setData(await authenticatedFetch((s) => getTrainingDashboard(s, { from: from || undefined, to: to || undefined })));
    } catch (err) {
      setError(errorMessage(err, "Could not load the training dashboard"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [from, to]);

  useEffect(() => { void load(); }, [load]);

  async function download() {
    setBusy(true);
    try {
      saveDownloadedFile(await authenticatedFetch((s) => exportTraining(s, { from: from || undefined, to: to || undefined })));
    } catch (err) {
      setError(errorMessage(err, "Could not export the training report"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="grid gap-5">
      <div className="flex flex-wrap items-end gap-3">
        <Field label="Courses from"><input type="date" className="input" value={from} onChange={(e) => setFrom(e.target.value)} /></Field>
        <Field label="to"><input type="date" className="input" value={to} onChange={(e) => setTo(e.target.value)} /></Field>
        <button type="button" className="btn btn-secondary btn-md" disabled={busy} onClick={download}><Icon name="download" size={16} /> Export CSV</button>
      </div>
      {error ? <ErrorState message={error} onRetry={load} /> : null}
      {!data ? <Skeleton className="h-48 w-full" /> : (
        <>
          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <StatCard label="Employees trained" value={data.employeesTrained} icon="users" meta={`${data.participations} participations`} />
            <StatCard label="Completion rate" value={pct(data.completionRate)} icon="check" tone="sage" meta={`${data.completed} completed`} />
            <StatCard label="Training spend" value={formatMoney(data.expenditure)} icon="cash" tone="gold" />
            <StatCard label="Training hours" value={data.totalHours.toFixed(1)} icon="clock" tone="info" meta={`${data.hoursPerTrainedEmployee.toFixed(1)} per trained employee`} />
          </div>
          {data.pendingRequests > 0 || data.openRecommendations > 0 ? (
            <p className="alert alert-info">
              {data.pendingRequests} enrolment request{data.pendingRequests === 1 ? "" : "s"} waiting for a decision ·{" "}
              {data.openRecommendations} open recommendation{data.openRecommendations === 1 ? "" : "s"} from performance reviews
            </p>
          ) : null}
          <div className="grid gap-5 lg:grid-cols-2">
            <GroupTable title="By department" rows={data.byDepartment} />
            <GroupTable title="By branch" rows={data.byBranch} />
          </div>
          <div className="grid gap-5 lg:grid-cols-2">
            <AlertTable title="Certificates expiring or expired" rows={data.expiringCertificates} dateLabel="Expires" empty="No certificates expire in the next 60 days" />
            <AlertTable title="Failed or incomplete" rows={data.failedOrIncomplete} dateLabel="Recorded" empty="Nobody has failed or left a course incomplete" />
          </div>
        </>
      )}
    </div>
  );
}

function GroupTable({ title, rows }: { title: string; rows: GroupStat[] }) {
  return (
    <section className="panel grid gap-2">
      <h2 className="heading-md">{title}</h2>
      {rows.length === 0 ? <EmptyState compact icon="book" title="No training yet" /> : (
        <div className="overflow-x-auto">
          <table className="data-table">
            <thead><tr><th>Name</th><th className="num">Trained</th><th className="num">Completion</th><th className="num">Hours</th><th className="num">Spend</th></tr></thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.id ?? r.name}>
                  <td className="font-semibold">{r.name}</td>
                  <td className="num tabular">{r.employeesTrained}</td>
                  <td className="num tabular">{pct(r.completionRate)}</td>
                  <td className="num tabular">{r.hours.toFixed(1)}</td>
                  <td className="num tabular">{formatMoney(r.expenditure)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}

function AlertTable({ title, rows, dateLabel, empty }: { title: string; rows: CertificateAlert[]; dateLabel: string; empty: string }) {
  return (
    <section className="panel grid gap-2">
      <h2 className="heading-md">{title}</h2>
      {rows.length === 0 ? <p className="text-sm text-ink-soft">{empty}</p> : (
        <table className="data-table">
          <thead><tr><th>Employee</th><th>Course</th><th>{dateLabel}</th></tr></thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.enrollmentId}>
                <td className="font-semibold">{r.employeeName}</td>
                <td className="text-sm">{r.courseTitle}</td>
                <td className="text-sm">{formatDate(r.date)} {r.expired ? <span className="badge badge-danger ml-1">Expired</span> : null}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}
