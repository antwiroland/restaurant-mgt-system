"use client";

import { useCallback, useEffect, useState } from "react";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, ErrorState, StatCard, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { Field, errorMessage, formatDate } from "@/features/hr/ui";
import { getCycles, getPerformanceDashboard, type CycleSummary, type GroupScore, type PerformanceDashboard, type ReviewStatus } from "@/lib/performanceApi";

const fmt = (v?: number | null) => (v === null || v === undefined ? "—" : v.toFixed(2));

export function PerformanceOverview() {
  const { authenticatedFetch } = useStaffSession();
  const [cycles, setCycles] = useState<CycleSummary[]>([]);
  const [cycleId, setCycleId] = useState("");
  const [data, setData] = useState<PerformanceDashboard | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    authenticatedFetch((s) => getCycles(s)).then(setCycles).catch(() => setCycles([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const load = useCallback(async () => {
    setError("");
    try {
      setData(await authenticatedFetch((s) => getPerformanceDashboard(s, { cycleId: cycleId || undefined })));
    } catch (err) {
      setError(errorMessage(err, "Could not load the performance dashboard"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [cycleId]);

  useEffect(() => { void load(); }, [load]);

  if (error) return <ErrorState message={error} onRetry={load} />;
  if (!data) return <Skeleton className="h-48 w-full" />;

  return (
    <div className="grid gap-5">
      <Field label="Cycle" className="w-64">
        <select className="select" value={cycleId} onChange={(e) => setCycleId(e.target.value)}>
          <option value="">All cycles</option>
          {cycles.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
        </select>
      </Field>
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <StatCard label="Reviews" value={data.reviews} icon="users" />
        <StatCard label="Average score" value={fmt(data.averageScore)} icon="star" tone="gold" meta="Finalised reviews" />
        <StatCard label="Outstanding evaluations" value={data.outstandingEvaluations} icon="clipboard" tone="info" meta="In open cycles" />
        <StatCard label="Overdue evaluations" value={data.overdueEvaluations} icon="alert" tone={data.overdueEvaluations > 0 ? "danger" : "neutral"} />
      </div>
      <section className="panel grid gap-2">
        <h2 className="heading-md">Progress</h2>
        <div className="flex flex-wrap gap-2">
          {(Object.keys(data.byStatus) as ReviewStatus[]).map((s) => (
            <span key={s} className="badge badge-neutral">{humanize(s)}: <strong className="ml-1 tabular">{data.byStatus[s]}</strong></span>
          ))}
        </div>
      </section>
      <div className="grid gap-5 lg:grid-cols-2">
        <ScoreTable title="By department" rows={data.byDepartment} />
        <ScoreTable title="By branch" rows={data.byBranch} />
      </div>
      <section className="panel grid gap-2">
        <h2 className="heading-md">Trend across cycles</h2>
        {data.trend.length === 0 ? <EmptyState compact icon="trend" title="No finalised reviews yet" /> : (
          <table className="data-table">
            <thead><tr><th>Cycle</th><th>Period end</th><th className="num">Reviews</th><th className="num">Average</th><th>Change</th></tr></thead>
            <tbody>
              {data.trend.map((t, i) => {
                const prev = i > 0 ? data.trend[i - 1].averageScore : null;
                const delta = prev != null && t.averageScore != null ? t.averageScore - prev : null;
                return (
                  <tr key={t.cycleId}>
                    <td className="font-semibold">{t.cycleName}</td>
                    <td className="text-sm">{formatDate(t.periodEnd)}</td>
                    <td className="num tabular">{t.reviews}</td>
                    <td className="num tabular">{fmt(t.averageScore)}</td>
                    <td className={`tabular text-sm ${delta == null ? "" : delta >= 0 ? "text-success-on" : "text-danger-on"}`}>
                      {delta == null ? "—" : `${delta >= 0 ? "+" : ""}${delta.toFixed(2)}`}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        )}
      </section>
    </div>
  );
}

function ScoreTable({ title, rows }: { title: string; rows: GroupScore[] }) {
  return (
    <section className="panel grid gap-2">
      <h2 className="heading-md">{title}</h2>
      {rows.length === 0 ? <EmptyState compact icon="chart" title="No finalised reviews" /> : (
        <table className="data-table">
          <thead><tr><th>Name</th><th className="num">Reviews</th><th className="num">Average</th></tr></thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.id ?? r.name}><td>{r.name}</td><td className="num tabular">{r.reviews}</td><td className="num tabular">{fmt(r.averageScore)}</td></tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}
