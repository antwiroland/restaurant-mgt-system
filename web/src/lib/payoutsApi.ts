import { apiRequest, type StaffSession } from "@/lib/apiClient";

export type BatchStatus = "DRAFT" | "PENDING_APPROVAL" | "APPROVED" | "PROCESSING" | "SUCCESSFUL" | "FAILED" | "CANCELLED";
export type ItemStatus = "QUEUED" | "PROCESSING" | "SUCCESSFUL" | "FAILED" | "REVERSED" | "CANCELLED";

export type ProviderInfo = { name: string; configured: boolean; message?: string | null };
export type ProviderBank = { code: string; name: string; type: "ghipss" | "mobile_money" | string };

export type BatchSummary = {
  id: string; batchNumber: string; runId: string; runNumber?: string | null; branchName?: string | null; status: BatchStatus;
  provider: string; currency: string; total: number; paid: number; payments: number; byStatus: Partial<Record<ItemStatus, number>>;
  unconfirmed: number; createdBy?: string | null; createdAt: string; submittedBy?: string | null; submittedAt?: string | null;
  approvedBy?: string | null; approvedAt?: string | null; decisionNote?: string | null; startedBy?: string | null; startedAt?: string | null;
  completedAt?: string | null; cancelledBy?: string | null; cancelledAt?: string | null; cancelReason?: string | null;
};
export type PayoutEvent = { reference: string; action: string; outcome: string; providerStatus?: string | null; message?: string | null; at: string };
export type PayoutItem = {
  id: string; batchId: string; payslipId: string; employeeId: string; employeeName: string; employeeNumber?: string | null; amount: number;
  method: "BANK" | "MOBILE_MONEY"; destination: string; status: ItemStatus; statusUnknown: boolean; attempt: number; reference: string;
  providerStatus?: string | null; failureReason?: string | null; sentAt?: string | null; lastCheckedAt?: string | null; completedAt?: string | null;
  events: PayoutEvent[];
};
export type BatchDetail = { summary: BatchSummary; items: PayoutItem[]; provider: string; providerConfigured: boolean; providerMessage?: string | null };
export type Excluded = { employeeId: string; employeeName: string; reason: string };
export type CreateResult = { batch: BatchDetail; excluded: Excluded[] };

const auth = (s: StaffSession) => ({ token: s.accessToken });
const base = "/hr/payroll/payouts";

export const getPayoutProvider = (s: StaffSession) => apiRequest<ProviderInfo>(`${base}/provider`, auth(s));
export const getProviderBanks = (s: StaffSession) => apiRequest<ProviderBank[]>(`${base}/banks`, auth(s));
export const getPayoutBatches = (s: StaffSession, runId?: string) =>
  apiRequest<BatchSummary[]>(`${base}${runId ? `?runId=${encodeURIComponent(runId)}` : ""}`, auth(s));
export const getPayoutBatch = (s: StaffSession, id: string) => apiRequest<BatchDetail>(`${base}/${id}`, auth(s));
export const createPayoutBatch = (s: StaffSession, runId: string, payslipIds?: string[]) =>
  apiRequest<CreateResult>(base, { ...auth(s), method: "POST", body: { runId, payslipIds } });
export const removePayoutItem = (s: StaffSession, id: string, itemId: string) =>
  apiRequest<BatchDetail>(`${base}/${id}/items/${itemId}`, { ...auth(s), method: "DELETE" });
export const submitPayoutBatch = (s: StaffSession, id: string) => apiRequest<BatchDetail>(`${base}/${id}/submit`, { ...auth(s), method: "POST" });
export const approvePayoutBatch = (s: StaffSession, id: string, confirmTotal: number, note?: string) =>
  apiRequest<BatchDetail>(`${base}/${id}/approve`, { ...auth(s), method: "POST", body: { confirmTotal, note } });
export const rejectPayoutBatch = (s: StaffSession, id: string, note?: string) =>
  apiRequest<BatchDetail>(`${base}/${id}/reject`, { ...auth(s), method: "POST", body: { note } });
export const cancelPayoutBatch = (s: StaffSession, id: string, note: string) =>
  apiRequest<BatchDetail>(`${base}/${id}/cancel`, { ...auth(s), method: "POST", body: { note } });
export const sendPayoutBatch = (s: StaffSession, id: string) => apiRequest<BatchDetail>(`${base}/${id}/send`, { ...auth(s), method: "POST" });
export const checkPayout = (s: StaffSession, itemId: string) => apiRequest<PayoutItem>(`${base}/items/${itemId}/check`, { ...auth(s), method: "POST" });
export const retryPayout = (s: StaffSession, itemId: string) => apiRequest<PayoutItem>(`${base}/items/${itemId}/retry`, { ...auth(s), method: "POST" });
export const cancelPayout = (s: StaffSession, itemId: string, note: string) =>
  apiRequest<PayoutItem>(`${base}/items/${itemId}/cancel`, { ...auth(s), method: "POST", body: { note } });

export const BATCH_STATUS_TONE: Record<BatchStatus, string> = {
  DRAFT: "badge-neutral", PENDING_APPROVAL: "badge-warning", APPROVED: "badge-info", PROCESSING: "badge-info",
  SUCCESSFUL: "badge-success", FAILED: "badge-danger", CANCELLED: "badge-neutral",
};
export const ITEM_STATUS_TONE: Record<ItemStatus, string> = {
  QUEUED: "badge-neutral", PROCESSING: "badge-info", SUCCESSFUL: "badge-success", FAILED: "badge-danger", REVERSED: "badge-danger", CANCELLED: "badge-neutral",
};

/** What a payment row can do (mirrors the server rules). */
export function itemActions(item: Pick<PayoutItem, "status" | "statusUnknown">, batchStarted: boolean) {
  const unknown = item.status === "PROCESSING" && item.statusUnknown;
  return {
    check: batchStarted && (item.status === "PROCESSING" || item.status === "FAILED" || item.status === "REVERSED" || item.status === "SUCCESSFUL"),
    retry: batchStarted && (item.status === "FAILED" || item.status === "REVERSED" || unknown),
    takeOut: item.status === "FAILED" || item.status === "REVERSED",
  };
}

/** The approver re-types the total: it must match to the cent. */
export function totalMatches(typed: string, total: number): boolean {
  const cleaned = typed.replace(/[^0-9.]/g, "");
  if (!cleaned || !/^\d+(\.\d{1,2})?$/.test(cleaned)) return false;
  return Math.round(Number(cleaned) * 100) === Math.round(total * 100);
}

export const STARTED: BatchStatus[] = ["PROCESSING", "SUCCESSFUL", "FAILED"];
