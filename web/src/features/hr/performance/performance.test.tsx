import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, test, vi } from "vitest";
import { EvaluationFormView } from "@/features/hr/performance/EvaluationFormView";
import { validateCycleDraft } from "@/features/hr/performance/CyclesPanel";
import { validateTemplateDraft } from "@/features/hr/performance/TemplatesPanel";
import { previewScore, type EvaluationForm } from "@/lib/performanceApi";
import { navForRole } from "@/lib/navigation";

const criteria = [
  { id: "c1", name: "Guest service", weight: 2 },
  { id: "c2", name: "Punctuality", weight: 1 },
];

const form = (over: Partial<EvaluationForm> = {}): EvaluationForm => ({
  id: "e1", reviewId: "r1", cycleName: "H2 2026", cycleStatus: "OPEN", periodStart: "2026-07-01", periodEnd: "2026-12-31",
  employeeId: "emp", employeeName: "Kofi Boateng", kind: "MANAGER", status: "PENDING", dueDate: "2026-12-20",
  scaleMin: 1, scaleMax: 5, criteria, ratings: [], version: 3, ...over,
});

describe("performance scoring and validation", () => {
  test("givenAllRatings_whenPreviewing_thenWeightedMeanLikeServer", () => {
    expect(previewScore(criteria, { c1: 5, c2: 2 })).toBe(4);
    expect(previewScore(criteria, { c1: 5 })).toBeNull();
  });

  test("givenBadTemplate_whenValidating_thenExplains", () => {
    expect(validateTemplateDraft("", 1, 5, [{ name: "A", description: "", weight: "1" }])).toMatch(/name/);
    expect(validateTemplateDraft("T", 5, 1, [{ name: "A", description: "", weight: "1" }])).toMatch(/scale/);
    expect(validateTemplateDraft("T", 1, 5, [{ name: "A", description: "", weight: "0" }])).toMatch(/weight/);
    expect(validateTemplateDraft("T", 1, 5, [{ name: "A", description: "", weight: "1" }, { name: "a", description: "", weight: "1" }])).toMatch(/different/);
    expect(validateTemplateDraft("T", 1, 5, [{ name: "A", description: "", weight: "1.5" }])).toBeNull();
  });

  test("givenBadCycle_whenValidating_thenExplains", () => {
    const ok = { name: "H2", templateId: "t", periodStart: "2026-07-01", periodEnd: "2026-12-31", selfDue: "2027-01-05", reviewDue: "2027-01-10", selfAssessment: true, peerReviews: false };
    expect(validateCycleDraft(ok)).toBeNull();
    expect(validateCycleDraft({ ...ok, periodEnd: "2026-06-01" })).toMatch(/end/);
    expect(validateCycleDraft({ ...ok, selfDue: "2027-02-01" })).toMatch(/Self-assessments/);
  });

  test("givenPerformanceGrant_whenBuildingNav_thenPerformanceShown", () => {
    const items = navForRole("CASHIER", (...codes) => codes.includes("hr.performance.manage"))
      .find((g) => g.title === "Human Resources")?.items.map((i) => i.href) ?? [];
    expect(items).toContain("/hr/performance");
  });
});

describe("evaluation form", () => {
  test("givenMissingRating_whenSubmitting_thenBlockedAndNothingSent", async () => {
    const onSave = vi.fn();
    render(<EvaluationFormView form={form()} onSave={onSave} />);
    await userEvent.click(screen.getAllByRole("radio", { name: "5" })[0]);
    await userEvent.click(screen.getByRole("button", { name: /Submit evaluation/ }));
    await userEvent.click(screen.getByRole("button", { name: "Yes, submit" }));
    expect(onSave).not.toHaveBeenCalled();
    expect(screen.getByRole("alert")).toHaveTextContent("1 left");
  });

  test("givenAllRatings_whenSubmitting_thenSendsRatingsScoreVersion", async () => {
    const onSave = vi.fn().mockResolvedValue(undefined);
    render(<EvaluationFormView form={form()} onSave={onSave} />);
    const fives = screen.getAllByRole("radio", { name: "5" });
    const twos = screen.getAllByRole("radio", { name: "2" });
    await userEvent.click(fives[0]);
    await userEvent.click(twos[1]);
    expect(screen.getByText("4.00")).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText("Strengths"), "Warm with guests");
    await userEvent.click(screen.getByRole("button", { name: /Submit evaluation/ }));
    await userEvent.click(screen.getByRole("button", { name: "Yes, submit" }));
    expect(onSave).toHaveBeenCalledWith(expect.objectContaining({
      submit: true, version: 3, strengths: "Warm with guests",
      ratings: [{ criterionId: "c1", rating: 5, comment: undefined }, { criterionId: "c2", rating: 2, comment: undefined }],
    }));
  });

  test("givenDraft_whenSaving_thenSubmitFalse", async () => {
    const onSave = vi.fn().mockResolvedValue(undefined);
    render(<EvaluationFormView form={form()} onSave={onSave} />);
    await userEvent.click(screen.getByRole("button", { name: "Save draft" }));
    expect(onSave).toHaveBeenCalledWith(expect.objectContaining({ submit: false, ratings: [] }));
  });

  test("givenSubmitted_whenShown_thenReadOnly", () => {
    render(<EvaluationFormView form={form({ status: "SUBMITTED", ratings: [{ criterionId: "c1", rating: 4 }, { criterionId: "c2", rating: 3 }] })} onSave={vi.fn()} />);
    expect(screen.queryByRole("button", { name: /Submit evaluation/ })).toBeNull();
    expect(screen.getAllByRole("radio", { name: "4" })[0]).toBeDisabled();
  });
});
