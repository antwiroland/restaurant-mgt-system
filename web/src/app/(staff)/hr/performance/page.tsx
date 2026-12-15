"use client";

import { useState } from "react";
import { PageHeader } from "@/components/ui";
import { HrGuard } from "@/features/hr/ui";
import { CyclesPanel } from "@/features/hr/performance/CyclesPanel";
import { PerformanceOverview } from "@/features/hr/performance/PerformanceOverview";
import { TemplatesPanel } from "@/features/hr/performance/TemplatesPanel";

type Tab = "overview" | "cycles" | "templates";

export default function PerformancePage() {
  const [tab, setTab] = useState<Tab>("overview");
  return (
    <HrGuard anyOf={["hr.performance.manage"]}>
      <div className="grid gap-5">
        <PageHeader eyebrow="Human Resources" title="Performance" icon="star"
          description="Run review cycles with weighted criteria, follow evaluations to completion, and share finalised reviews with staff." />
        <div className="segmented max-w-full overflow-x-auto" role="tablist">
          <button type="button" role="tab" aria-selected={tab === "overview"} onClick={() => setTab("overview")}>Overview</button>
          <button type="button" role="tab" aria-selected={tab === "cycles"} onClick={() => setTab("cycles")}>Review cycles</button>
          <button type="button" role="tab" aria-selected={tab === "templates"} onClick={() => setTab("templates")}>Templates</button>
        </div>
        {tab === "overview" ? <PerformanceOverview /> : tab === "cycles" ? <CyclesPanel /> : <TemplatesPanel />}
      </div>
    </HrGuard>
  );
}
