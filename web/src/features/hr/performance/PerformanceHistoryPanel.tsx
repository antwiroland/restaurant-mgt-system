"use client";

import { useEffect, useState } from "react";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { errorMessage, formatDate } from "@/features/hr/ui";
import { REVIEW_STATUS_TONE, getEmployeeHistory, type HistoryEntry } from "@/lib/performanceApi";

/** An employee's review history, for HR (employee page, Performance tab). */
export function PerformanceHistoryPanel({ employeeId }: { employeeId: string }) {
  const { authenticatedFetch } = useStaffSession();
  const [rows, setRows] = useState<HistoryEntry[] | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    authenticatedFetch((s) => getEmployeeHistory(s, employeeId)).then(setRows)
      .catch((err) => setError(errorMessage(err, "Could not load the performance history")));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [employeeId]);

  if (error) return <p className="alert alert-danger" role="alert">{error}</p>;
  if (!rows) return <Skeleton className="h-24 w-full" />;
  if (rows.length === 0) return <EmptyState compact icon="star" title="No performance reviews yet" />;
  return (
    <div className="overflow-x-auto">
      <table className="data-table">
        <thead><tr><th>Cycle</th><th>Period</th><th>Reviewed</th><th>Reviewer</th><th className="num">Score</th><th>Rating</th><th>Development</th><th>Status</th></tr></thead>
        <tbody>
          {rows.map((h) => (
            <tr key={h.reviewId}>
              <td className="font-semibold">{h.cycleName}</td>
              <td className="text-sm">{formatDate(h.periodStart)} – {formatDate(h.periodEnd)}</td>
              <td className="text-sm">{formatDate(h.reviewDate)}</td>
              <td className="text-sm">{h.reviewers ?? "—"}</td>
              <td className="num tabular">{h.overallScore?.toFixed(2) ?? "—"}</td>
              <td className="text-sm">{h.ratingLabel ?? "—"}</td>
              <td className="max-w-xs text-sm">{[h.recommendations, h.developmentObjectives].filter(Boolean).join(" · ") || "—"}</td>
              <td><span className={`badge badge-dot ${REVIEW_STATUS_TONE[h.status]}`}>{humanize(h.status)}</span></td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
