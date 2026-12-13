import { render, screen } from "@testing-library/react";
import { describe, expect, test } from "vitest";
import { validateResult, type ResultDraft } from "@/features/hr/training/ResultModal";
import { TrainingRecordView } from "@/features/hr/training/TrainingRecordPanel";
import { navForRole } from "@/lib/navigation";
import { canWithdraw, nextCourseStatuses, validateCourseDraft, type CourseInput, type Enrollment, type TrainingRecord } from "@/lib/trainingApi";

const course = (over: Partial<CourseInput> = {}): CourseInput => ({
  title: "Food hygiene", delivery: "INTERNAL", durationHours: 8, costPerParticipant: 250, startDate: "2026-12-01", endDate: "2026-12-02", ...over,
});

const enrollment = (over: Partial<Enrollment> = {}): Enrollment => ({
  id: "e1", courseId: "c1", courseTitle: "Food hygiene", courseStatus: "OPEN", startDate: "2026-12-20", employeeId: "emp",
  employeeName: "Kofi Boateng", status: "ENROLLED", source: "ASSIGNED", trainingHours: 0, createdAt: "2026-12-01T10:00:00Z", ...over,
});

const result = (over: Partial<ResultDraft> = {}): ResultDraft => ({
  hours: "", status: "COMPLETED", completedOn: "", score: "", expiresOn: "", note: "", ...over,
});

describe("training rules", () => {
  test("givenBadCourse_whenValidating_thenExplains", () => {
    expect(validateCourseDraft(course())).toBeNull();
    expect(validateCourseDraft(course({ title: " " }))).toMatch(/title/);
    expect(validateCourseDraft(course({ endDate: "2026-11-01" }))).toMatch(/end/);
    expect(validateCourseDraft(course({ costPerParticipant: -1 }))).toMatch(/Cost/);
    expect(validateCourseDraft(course({ maxParticipants: 0 }))).toMatch(/Maximum/);
    expect(validateCourseDraft(course({ certificateValidMonths: 1.5 }))).toMatch(/months/);
  });

  test("givenCourseStatus_whenListingNext_thenMatchesServerTransitions", () => {
    expect(nextCourseStatuses("PLANNED")).toEqual(["OPEN", "IN_PROGRESS", "CANCELLED"]);
    expect(nextCourseStatuses("IN_PROGRESS")).toEqual(["COMPLETED", "CANCELLED"]);
    expect(nextCourseStatuses("COMPLETED")).toEqual([]);
    expect(nextCourseStatuses("CANCELLED")).toEqual([]);
  });

  test("givenEnrolment_whenCheckingWithdraw_thenOnlyBeforeStart", () => {
    expect(canWithdraw(enrollment({ status: "REQUESTED", courseStatus: "IN_PROGRESS" }))).toBe(true);
    expect(canWithdraw(enrollment())).toBe(true);
    expect(canWithdraw(enrollment({ courseStatus: "IN_PROGRESS" }))).toBe(false);
    expect(canWithdraw(enrollment({ status: "COMPLETED", courseStatus: "COMPLETED" }))).toBe(false);
  });

  test("givenBadResult_whenValidating_thenExplains", () => {
    expect(validateResult(result({ hours: "7.5", score: "82" }), "2026-12-13")).toBeNull();
    expect(validateResult(result({ completedOn: "2026-12-20" }), "2026-12-13")).toMatch(/future/);
    expect(validateResult(result({ hours: "-1" }), "2026-12-13")).toMatch(/negative/);
    expect(validateResult(result({ status: "FAILED" }), "2026-12-13", true)).toMatch(/certificate/);
  });
});

describe("training record", () => {
  test("givenRecord_whenRendered_thenShowsTotalsAndCourses", () => {
    const record: TrainingRecord = {
      employeeId: "emp", employeeName: "Kofi Boateng", totalHours: 7.5, totalCost: 250, completed: 1, ongoing: 0, upcoming: 1, failedOrIncomplete: 0,
      enrollments: [
        enrollment({ id: "a", status: "COMPLETED", courseStatus: "COMPLETED", trainingHours: 7.5, assessmentScore: 82, certificateExpiresOn: "2027-12-12" }),
        enrollment({ id: "b", courseTitle: "Wine service", source: "RECOMMENDED" }),
      ],
    };
    render(<TrainingRecordView record={record} />);
    expect(screen.getByText("Wine service")).toBeInTheDocument();
    expect(screen.getByText("Recommended")).toBeInTheDocument();
    expect(screen.getByText("82")).toBeInTheDocument();
    expect(screen.getByText("Training spend")).toBeInTheDocument();
  });

  test("givenOwnRecordWithoutCost_whenRendered_thenHidesSpend", () => {
    render(<TrainingRecordView record={{ enrollments: [], totalHours: 0, totalCost: null, completed: 0, ongoing: 0, upcoming: 0, failedOrIncomplete: 0 }} />);
    expect(screen.queryByText("Training spend")).toBeNull();
    expect(screen.getByText("No training yet")).toBeInTheDocument();
  });
});

describe("training navigation", () => {
  test("givenTrainingPermission_whenBuildingNav_thenShowsTraining", () => {
    const hrefs = (can: (...c: string[]) => boolean) =>
      navForRole("MANAGER", can).flatMap((g) => g.items).map((i) => i.href).filter((h) => h.includes("training"));
    expect(hrefs((...c) => c.includes("hr.training.manage") || c.includes("self"))).toEqual(["/hr/training", "/hr/my-training"]);
    expect(hrefs((...c) => c.includes("self"))).toEqual(["/hr/my-training"]);
  });
});
