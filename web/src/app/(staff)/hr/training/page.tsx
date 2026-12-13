"use client";

import { useState } from "react";
import { PageHeader } from "@/components/ui";
import { HrGuard } from "@/features/hr/ui";
import { CoursesPanel } from "@/features/hr/training/CoursesPanel";
import { RecommendationsPanel } from "@/features/hr/training/RecommendationsPanel";
import { TrainingOverview } from "@/features/hr/training/TrainingOverview";

type Tab = "overview" | "courses" | "recommendations";

export default function TrainingPage() {
  const [tab, setTab] = useState<Tab>("overview");
  return (
    <HrGuard anyOf={["hr.training.manage"]}>
      <div className="grid gap-5">
        <PageHeader eyebrow="Human Resources" title="Training" icon="book"
          description="Plan courses, assign staff or approve their requests, record attendance, results and certificates, and follow up review recommendations." />
        <div className="segmented max-w-full overflow-x-auto" role="tablist">
          <button type="button" role="tab" aria-selected={tab === "overview"} onClick={() => setTab("overview")}>Overview</button>
          <button type="button" role="tab" aria-selected={tab === "courses"} onClick={() => setTab("courses")}>Courses</button>
          <button type="button" role="tab" aria-selected={tab === "recommendations"} onClick={() => setTab("recommendations")}>Review recommendations</button>
        </div>
        {tab === "overview" ? <TrainingOverview /> : tab === "courses" ? <CoursesPanel /> : <RecommendationsPanel />}
      </div>
    </HrGuard>
  );
}
