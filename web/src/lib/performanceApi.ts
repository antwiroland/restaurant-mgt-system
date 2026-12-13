import { apiRequest, downloadFile, type DownloadedFile, type StaffSession } from "@/lib/apiClient";

export type CycleStatus = "DRAFT" | "OPEN" | "CLOSED";
export type ReviewStatus = "PENDING" | "IN_PROGRESS" | "SUBMITTED" | "REVIEWED" | "COMPLETED";
export type EvaluationKind = "MANAGER" | "SELF" | "SUPERVISOR" | "PEER";
export type EvaluationStatus = "PENDING" | "SUBMITTED";

export type Criterion = { id: string; name: string; description?: string | null; weight: number };
export type ReviewTemplate = {
  id: string; name: string; description?: string | null; scaleMin: number; scaleMax: number; active: boolean;
  criteria: Criterion[]; inUse: boolean;
};
export type TemplateInput = {
  name: string; description?: string; scaleMin: number; scaleMax: number; active?: boolean;
  criteria: { name: string; description?: string; weight: number }[];
};

export type CycleSummary = {
  id: string; name: string; templateId: string; templateName?: string | null; periodStart: string; periodEnd: string;
  selfDue?: string | null; reviewDue: string; status: CycleStatus; selfAssessment: boolean; peerReviews: boolean;
  participants: number; finalised: number;
};
export type CycleInput = {
  name: string; templateId: string; periodStart: string; periodEnd: string; selfDue?: string | null; reviewDue: string;
  selfAssessment: boolean; peerReviews: boolean;
};
export type ReviewRow = {
  id: string; employeeId: string; employeeNumber?: string | null; employeeName: string; departmentName?: string | null;
  branchName?: string | null; status: ReviewStatus; managerScore?: number | null; selfScore?: number | null;
  overallScore?: number | null; ratingLabel?: string | null; evaluations: number; pendingEvaluations: number; overdue: boolean;
  finalizedAt?: string | null; releasedAt?: string | null;
};
export type CycleDetail = { cycle: CycleSummary; template: ReviewTemplate; reviews: ReviewRow[] };

export type Rating = { criterionId: string; rating: number; comment?: string | null };
export type EvaluationView = {
  id: string; kind: EvaluationKind; status: EvaluationStatus; evaluatorUserId?: string | null; evaluatorName: string;
  dueDate?: string | null; overdue: boolean; weightedScore?: number | null; strengths?: string | null; improvements?: string | null;
  goalsAchieved?: string | null; challenges?: string | null; trainingRecommendations?: string | null; comments?: string | null;
  submittedAt?: string | null; ratings: Rating[];
};
export type ReviewDetail = {
  id: string; cycleId: string; cycleName: string; periodStart: string; periodEnd: string; employeeId: string; employeeName: string;
  status: ReviewStatus; overallScore?: number | null; ratingLabel?: string | null; recommendations?: string | null;
  developmentObjectives?: string | null; hrComments?: string | null; finalizedAt?: string | null; releasedAt?: string | null;
  scaleMin: number; scaleMax: number; criteria: Criterion[]; evaluations: EvaluationView[];
};
export type Assignment = {
  evaluationId: string; reviewId: string; cycleId: string; cycleName: string; kind: EvaluationKind; status: EvaluationStatus;
  employeeId?: string | null; employeeName?: string | null; dueDate?: string | null; overdue: boolean;
  weightedScore?: number | null; submittedAt?: string | null;
};
export type EvaluationForm = {
  id: string; reviewId: string; cycleName: string; cycleStatus: CycleStatus; periodStart: string; periodEnd: string;
  employeeId: string; employeeName: string; kind: EvaluationKind; status: EvaluationStatus; dueDate?: string | null;
  scaleMin: number; scaleMax: number; criteria: Criterion[]; ratings: Rating[];
  strengths?: string | null; improvements?: string | null; goalsAchieved?: string | null; challenges?: string | null;
  trainingRecommendations?: string | null; comments?: string | null; weightedScore?: number | null; submittedAt?: string | null;
  version: number;
};
export type EvaluationInput = {
  ratings: Rating[]; strengths?: string; improvements?: string; goalsAchieved?: string; challenges?: string;
  trainingRecommendations?: string; comments?: string; submit: boolean; version?: number;
};
export type HistoryEntry = {
  reviewId: string; cycleId: string; cycleName: string; periodStart: string; periodEnd: string; reviewDate?: string | null;
  reviewers?: string | null; status: ReviewStatus; overallScore?: number | null; ratingLabel?: string | null;
  recommendations?: string | null; developmentObjectives?: string | null;
};
export type GroupScore = { id?: string | null; name: string; averageScore?: number | null; reviews: number };
export type TrendPoint = { cycleId: string; cycleName: string; periodEnd: string; averageScore?: number | null; reviews: number };
export type PerformanceDashboard = {
  reviews: number; byStatus: Record<ReviewStatus, number>; outstandingEvaluations: number; overdueEvaluations: number;
  averageScore?: number | null; byDepartment: GroupScore[]; byBranch: GroupScore[]; trend: TrendPoint[];
};
export type EvaluatorCandidate = { id: string; name: string; role: string; branchName?: string | null };

const auth = (s: StaffSession) => ({ token: s.accessToken });
const base = "/hr/performance";

export const getTemplates = (s: StaffSession) => apiRequest<ReviewTemplate[]>(`${base}/templates`, auth(s));
export const createTemplate = (s: StaffSession, body: TemplateInput) =>
  apiRequest<ReviewTemplate>(`${base}/templates`, { ...auth(s), method: "POST", body });
export const updateTemplate = (s: StaffSession, id: string, body: TemplateInput) =>
  apiRequest<ReviewTemplate>(`${base}/templates/${id}`, { ...auth(s), method: "PUT", body });

export const getCycles = (s: StaffSession) => apiRequest<CycleSummary[]>(`${base}/cycles`, auth(s));
export const getCycle = (s: StaffSession, id: string) => apiRequest<CycleDetail>(`${base}/cycles/${id}`, auth(s));
export const createCycle = (s: StaffSession, body: CycleInput) =>
  apiRequest<CycleDetail>(`${base}/cycles`, { ...auth(s), method: "POST", body });
export const updateCycle = (s: StaffSession, id: string, body: CycleInput) =>
  apiRequest<CycleDetail>(`${base}/cycles/${id}`, { ...auth(s), method: "PUT", body });
export const addParticipants = (s: StaffSession, id: string, body: { employeeIds?: string[]; departmentIds?: string[]; branchIds?: string[] }) =>
  apiRequest<CycleDetail>(`${base}/cycles/${id}/participants`, { ...auth(s), method: "POST", body });
export const openCycle = (s: StaffSession, id: string) => apiRequest<CycleDetail>(`${base}/cycles/${id}/open`, { ...auth(s), method: "POST" });
export const closeCycle = (s: StaffSession, id: string) => apiRequest<CycleDetail>(`${base}/cycles/${id}/close`, { ...auth(s), method: "POST" });
export const exportCycle = (s: StaffSession, id: string): Promise<DownloadedFile> =>
  downloadFile(s, `${base}/cycles/${id}/export`, "performance.csv");

export const getReview = (s: StaffSession, id: string) => apiRequest<ReviewDetail>(`${base}/reviews/${id}`, auth(s));
export const removeReview = (s: StaffSession, id: string) => apiRequest<void>(`${base}/reviews/${id}`, { ...auth(s), method: "DELETE" });
export const addEvaluator = (s: StaffSession, id: string, body: { userId: string; kind: EvaluationKind }) =>
  apiRequest<ReviewDetail>(`${base}/reviews/${id}/evaluators`, { ...auth(s), method: "POST", body });
export const removeEvaluation = (s: StaffSession, id: string) =>
  apiRequest<ReviewDetail>(`${base}/evaluations/${id}`, { ...auth(s), method: "DELETE" });
export const finalizeReview = (s: StaffSession, id: string, body: { recommendations?: string; developmentObjectives?: string; hrComments?: string }) =>
  apiRequest<ReviewDetail>(`${base}/reviews/${id}/finalize`, { ...auth(s), method: "POST", body });
export const releaseReview = (s: StaffSession, id: string) =>
  apiRequest<ReviewDetail>(`${base}/reviews/${id}/release`, { ...auth(s), method: "POST" });
export const getEmployeeHistory = (s: StaffSession, employeeId: string) =>
  apiRequest<HistoryEntry[]>(`${base}/employees/${employeeId}/history`, auth(s));
export const getEvaluatorCandidates = (s: StaffSession) => apiRequest<EvaluatorCandidate[]>(`${base}/evaluator-candidates`, auth(s));
export const getPerformanceDashboard = (s: StaffSession, params: { cycleId?: string; branchId?: string } = {}) => {
  const q = new URLSearchParams();
  if (params.cycleId) q.set("cycleId", params.cycleId);
  if (params.branchId) q.set("branchId", params.branchId);
  const text = q.toString();
  return apiRequest<PerformanceDashboard>(`${base}/dashboard${text ? `?${text}` : ""}`, auth(s));
};

export const getMyEvaluations = (s: StaffSession) => apiRequest<Assignment[]>(`${base}/my-evaluations`, auth(s));
export const getEvaluation = (s: StaffSession, id: string) => apiRequest<EvaluationForm>(`${base}/evaluations/${id}`, auth(s));
export const saveEvaluation = (s: StaffSession, id: string, body: EvaluationInput) =>
  apiRequest<EvaluationForm>(`${base}/evaluations/${id}`, { ...auth(s), method: "PUT", body });
export const getMyReviews = (s: StaffSession) => apiRequest<ReviewDetail[]>(`${base}/my-reviews`, auth(s));

/** Weighted mean, same arithmetic as the server (shown live while an evaluator fills in the form). */
export function previewScore(criteria: Criterion[], ratings: Record<string, number | undefined>): number | null {
  let total = 0;
  let weights = 0;
  for (const c of criteria) {
    const r = ratings[c.id];
    if (r === undefined) return null;
    total += r * c.weight;
    weights += c.weight;
  }
  return weights === 0 ? null : Math.round((total / weights) * 100) / 100;
}

export const REVIEW_STATUS_TONE: Record<ReviewStatus, string> = {
  PENDING: "badge-neutral",
  IN_PROGRESS: "badge-warning",
  SUBMITTED: "badge-info",
  REVIEWED: "badge-gold",
  COMPLETED: "badge-success",
};

export const CYCLE_STATUS_TONE: Record<CycleStatus, string> = {
  DRAFT: "badge-neutral",
  OPEN: "badge-success",
  CLOSED: "badge-info",
};

export const KIND_LABEL: Record<EvaluationKind, string> = {
  MANAGER: "Manager",
  SELF: "Self-assessment",
  SUPERVISOR: "Supervisor",
  PEER: "Peer",
};
