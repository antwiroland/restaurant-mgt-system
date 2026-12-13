import { API_PREFIX, apiRequest, downloadFile, rawError, type DownloadedFile, type StaffSession } from "@/lib/apiClient";

export type CourseStatus = "PLANNED" | "OPEN" | "IN_PROGRESS" | "COMPLETED" | "CANCELLED";
export type CourseDelivery = "INTERNAL" | "EXTERNAL";
export type EnrollmentStatus = "REQUESTED" | "ENROLLED" | "REJECTED" | "WITHDRAWN" | "COMPLETED" | "FAILED" | "INCOMPLETE";
export type EnrollmentSource = "ASSIGNED" | "REQUESTED" | "RECOMMENDED";
export type RecommendationStatus = "OPEN" | "ASSIGNED" | "DISMISSED";

export type CourseInput = {
  title: string; description?: string | null; category?: string | null; delivery: CourseDelivery; provider?: string | null;
  trainer?: string | null; location?: string | null; startDate?: string | null; endDate?: string | null; durationHours: number;
  costPerParticipant: number; maxParticipants?: number | null; prerequisites?: string | null; prerequisiteCourseId?: string | null;
  certificateValidMonths?: number | null; branchId?: string | null;
};
export type CourseSummary = {
  id: string; title: string; category?: string | null; delivery: CourseDelivery; provider?: string | null; trainer?: string | null;
  location?: string | null; startDate?: string | null; endDate?: string | null; durationHours: number; costPerParticipant: number;
  maxParticipants?: number | null; status: CourseStatus; branchId?: string | null; branchName?: string | null;
  participants: number; pendingRequests: number; completed: number;
};
export type Enrollment = {
  id: string; courseId: string; courseTitle: string; courseStatus: CourseStatus; startDate?: string | null; endDate?: string | null;
  employeeId: string; employeeName: string; status: EnrollmentStatus; source: EnrollmentSource; recommendationId?: string | null;
  requestReason?: string | null; decisionNote?: string | null; hoursAttended?: number | null; trainingHours: number;
  completedOn?: string | null; assessmentScore?: number | null; resultNote?: string | null; certificateDocumentId?: string | null;
  certificateExpiresOn?: string | null; createdAt: string;
};
export type CourseDetail = {
  course: CourseSummary; description?: string | null; prerequisites?: string | null; prerequisiteCourseId?: string | null;
  prerequisiteCourseTitle?: string | null; certificateValidMonths?: number | null; enrollments: Enrollment[];
};
export type EnrollResult = { added: number; skipped: string[]; course: CourseDetail };
export type CatalogEntry = {
  id: string; title: string; description?: string | null; category?: string | null; delivery: CourseDelivery; provider?: string | null;
  trainer?: string | null; location?: string | null; startDate?: string | null; endDate?: string | null; durationHours: number;
  status: CourseStatus; prerequisites?: string | null; placesLeft?: number | null; branchName?: string | null;
  myStatus?: EnrollmentStatus | null; myEnrollmentId?: string | null;
};
export type TrainingRecord = {
  employeeId?: string | null; employeeName?: string | null; enrollments: Enrollment[]; totalHours: number; totalCost?: number | null;
  completed: number; ongoing: number; upcoming: number; failedOrIncomplete: number;
};
export type Recommendation = {
  id: string; reviewId: string; employeeId: string; employeeName: string; text: string; status: RecommendationStatus;
  courseId?: string | null; courseTitle?: string | null; createdAt: string; resolvedAt?: string | null;
};
export type GroupStat = {
  id?: string | null; name: string; employeesTrained: number; participations: number; completed: number;
  completionRate?: number | null; hours: number; expenditure: number;
};
export type CertificateAlert = { enrollmentId: string; employeeId: string; employeeName: string; courseTitle: string; date?: string | null; expired: boolean };
export type TrainingDashboard = {
  employeesTrained: number; participations: number; completed: number; completionRate?: number | null; expenditure: number;
  totalHours: number; hoursPerTrainedEmployee: number; pendingRequests: number; openRecommendations: number;
  byDepartment: GroupStat[]; byBranch: GroupStat[]; expiringCertificates: CertificateAlert[]; failedOrIncomplete: CertificateAlert[];
};
export type ReportRange = { from?: string; to?: string; branchId?: string };

const auth = (s: StaffSession) => ({ token: s.accessToken });
const base = "/hr/training";
function rangeQuery(r: ReportRange): string {
  const q = new URLSearchParams();
  if (r.from) q.set("from", r.from);
  if (r.to) q.set("to", r.to);
  if (r.branchId) q.set("branchId", r.branchId);
  const text = q.toString();
  return text ? `?${text}` : "";
}

export const getCourses = (s: StaffSession, status?: CourseStatus) =>
  apiRequest<CourseSummary[]>(`${base}/courses${status ? `?status=${status}` : ""}`, auth(s));
export const getCourse = (s: StaffSession, id: string) => apiRequest<CourseDetail>(`${base}/courses/${id}`, auth(s));
export const createCourse = (s: StaffSession, body: CourseInput) =>
  apiRequest<CourseDetail>(`${base}/courses`, { ...auth(s), method: "POST", body });
export const updateCourse = (s: StaffSession, id: string, body: CourseInput) =>
  apiRequest<CourseDetail>(`${base}/courses/${id}`, { ...auth(s), method: "PUT", body });
export const setCourseStatus = (s: StaffSession, id: string, status: CourseStatus) =>
  apiRequest<CourseDetail>(`${base}/courses/${id}/status`, { ...auth(s), method: "POST", body: { status } });
export const enroll = (s: StaffSession, id: string, body: { employeeIds?: string[]; departmentIds?: string[]; branchIds?: string[]; overridePrerequisite?: boolean }) =>
  apiRequest<EnrollResult>(`${base}/courses/${id}/enroll`, { ...auth(s), method: "POST", body });
export const decideEnrollment = (s: StaffSession, id: string, body: { approve: boolean; note?: string; overridePrerequisite?: boolean }) =>
  apiRequest<Enrollment>(`${base}/enrollments/${id}/decision`, { ...auth(s), method: "POST", body });
export const recordAttendance = (s: StaffSession, id: string, hoursAttended: number) =>
  apiRequest<Enrollment>(`${base}/enrollments/${id}/attendance`, { ...auth(s), method: "POST", body: { hoursAttended } });
export const recordResult = (s: StaffSession, id: string, body: { status: EnrollmentStatus; completedOn?: string | null; assessmentScore?: number | null; certificateExpiresOn?: string | null; note?: string }) =>
  apiRequest<Enrollment>(`${base}/enrollments/${id}/result`, { ...auth(s), method: "POST", body });

export async function uploadCertificate(s: StaffSession, id: string, file: File, expiresOn?: string): Promise<Enrollment> {
  const form = new FormData();
  form.append("file", file);
  const q = expiresOn ? `?expiresOn=${encodeURIComponent(expiresOn)}` : "";
  const response = await fetch(`${API_PREFIX}${base}/enrollments/${id}/certificate${q}`, {
    method: "POST",
    headers: { Authorization: `Bearer ${s.accessToken}` },
    body: form,
    cache: "no-store",
  });
  if (!response.ok) throw await rawError(response, "Upload failed");
  return (await response.json()) as Enrollment;
}

export const getEmployeeTraining = (s: StaffSession, employeeId: string) => apiRequest<TrainingRecord>(`${base}/employees/${employeeId}`, auth(s));
export const getRecommendations = (s: StaffSession, status?: RecommendationStatus) =>
  apiRequest<Recommendation[]>(`${base}/recommendations${status ? `?status=${status}` : ""}`, auth(s));
export const assignRecommendation = (s: StaffSession, id: string, body: { courseId: string; overridePrerequisite?: boolean }) =>
  apiRequest<Recommendation>(`${base}/recommendations/${id}/assign`, { ...auth(s), method: "POST", body });
export const dismissRecommendation = (s: StaffSession, id: string) =>
  apiRequest<Recommendation>(`${base}/recommendations/${id}/dismiss`, { ...auth(s), method: "POST" });
export const getTrainingDashboard = (s: StaffSession, r: ReportRange = {}) => apiRequest<TrainingDashboard>(`${base}/dashboard${rangeQuery(r)}`, auth(s));
export const exportTraining = (s: StaffSession, r: ReportRange = {}): Promise<DownloadedFile> =>
  downloadFile(s, `${base}/export${rangeQuery(r)}`, "training.csv");

export const getCatalog = (s: StaffSession) => apiRequest<CatalogEntry[]>(`${base}/catalog`, auth(s));
export const requestCourse = (s: StaffSession, id: string, reason?: string) =>
  apiRequest<Enrollment>(`${base}/courses/${id}/request`, { ...auth(s), method: "POST", body: { reason: reason || null } });
export const withdrawEnrollment = (s: StaffSession, id: string) =>
  apiRequest<Enrollment>(`${base}/enrollments/${id}/withdraw`, { ...auth(s), method: "POST" });
export const getMyTraining = (s: StaffSession) => apiRequest<TrainingRecord>(`${base}/me`, auth(s));

export const COURSE_STATUS_TONE: Record<CourseStatus, string> = {
  PLANNED: "badge-neutral", OPEN: "badge-info", IN_PROGRESS: "badge-warning", COMPLETED: "badge-success", CANCELLED: "badge-danger",
};
export const ENROLLMENT_STATUS_TONE: Record<EnrollmentStatus, string> = {
  REQUESTED: "badge-warning", ENROLLED: "badge-info", REJECTED: "badge-neutral", WITHDRAWN: "badge-neutral",
  COMPLETED: "badge-success", FAILED: "badge-danger", INCOMPLETE: "badge-danger",
};

/** Next statuses HR can move a course to (mirrors the server). */
export function nextCourseStatuses(status: CourseStatus): CourseStatus[] {
  switch (status) {
    case "PLANNED": return ["OPEN", "IN_PROGRESS", "CANCELLED"];
    case "OPEN": return ["PLANNED", "IN_PROGRESS", "COMPLETED", "CANCELLED"];
    case "IN_PROGRESS": return ["COMPLETED", "CANCELLED"];
    default: return [];
  }
}

/** Checks a course draft the same way the server does. */
export function validateCourseDraft(c: CourseInput): string | null {
  if (!c.title.trim()) return "Give the course a title";
  if (c.title.trim().length > 160) return "The title must be 160 characters or fewer";
  if (c.startDate && c.endDate && c.endDate < c.startDate) return "The course must end on or after its start";
  if (!Number.isFinite(c.durationHours) || c.durationHours < 0) return "Duration cannot be negative";
  if (!Number.isFinite(c.costPerParticipant) || c.costPerParticipant < 0) return "Cost cannot be negative";
  if (c.maxParticipants != null && (!Number.isInteger(c.maxParticipants) || c.maxParticipants < 1)) return "Maximum participants must be a whole number of at least 1";
  if (c.certificateValidMonths != null && (!Number.isInteger(c.certificateValidMonths) || c.certificateValidMonths < 1)) return "Certificate validity must be a whole number of months";
  return null;
}

/** A request or a place can be withdrawn by the employee until the course starts (the server checks the same). */
export function canWithdraw(e: Pick<Enrollment, "status" | "courseStatus">): boolean {
  if (e.status === "REQUESTED") return true;
  return e.status === "ENROLLED" && e.courseStatus !== "IN_PROGRESS" && e.courseStatus !== "COMPLETED";
}
