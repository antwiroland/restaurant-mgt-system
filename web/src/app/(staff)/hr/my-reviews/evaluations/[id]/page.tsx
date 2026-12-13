"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { Icon } from "@/components/Icon";
import { Skeleton } from "@/components/Skeleton";
import { ErrorState, PageHeader } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { EvaluationFormView } from "@/features/hr/performance/EvaluationFormView";
import { errorMessage } from "@/features/hr/ui";
import { getEvaluation, saveEvaluation, type EvaluationForm, type EvaluationInput } from "@/lib/performanceApi";

export default function EvaluationPage() {
  const { id } = useParams<{ id: string }>();
  const { authenticatedFetch } = useStaffSession();
  const [form, setForm] = useState<EvaluationForm | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  const load = useCallback(async () => {
    setError("");
    try {
      setForm(await authenticatedFetch((s) => getEvaluation(s, id)));
    } catch (err) {
      setError(errorMessage(err, "Could not load the evaluation"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);

  useEffect(() => { void load(); }, [load]);

  async function save(input: EvaluationInput) {
    const saved = await authenticatedFetch((s) => saveEvaluation(s, id, input));
    setForm(saved);
    setNotice(input.submit ? "Evaluation submitted. Thank you." : "Draft saved.");
  }

  return (
    <div className="grid gap-5">
      <Link href="/hr/my-reviews" className="btn btn-ghost btn-sm w-fit"><Icon name="arrowLeft" size={16} /> My reviews</Link>
      {error ? <ErrorState message={error} onRetry={load} /> : !form ? <Skeleton className="h-64 w-full" /> : (
        <>
          <PageHeader eyebrow="Performance review" title={form.kind === "SELF" ? "Your self-assessment" : `Evaluation of ${form.employeeName}`} icon="star" />
          {notice ? <p className="alert alert-info" role="status">{notice}</p> : null}
          {/* key: a saved form (new version) resets the editor's state */}
          <EvaluationFormView key={`${form.id}-${form.version}`} form={form} onSave={save} />
        </>
      )}
    </div>
  );
}
