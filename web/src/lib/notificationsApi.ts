import { apiRequest, type StaffSession } from "@/lib/apiClient";

export type NotificationModule = "HR" | "PAYROLL" | "STORE" | "KITCHEN" | "MANAGEMENT" | "GENERAL";
export type NotificationPriority = "LOW" | "NORMAL" | "HIGH" | "URGENT";

export type AppNotification = {
  id: string; type: string; module: NotificationModule; category?: string | null; priority: NotificationPriority;
  title: string; message: string; actionLabel?: string | null; actionUrl?: string | null;
  relatedType?: string | null; relatedId?: string | null;
  createdAt: string; readAt?: string | null; expiresAt?: string | null; read: boolean;
};
export type NotificationPage = { items: AppNotification[]; page: number; size: number; total: number };
export type UnreadCount = { total: number; byModule: Partial<Record<NotificationModule, number>> };
export type NotificationFilters = { module?: NotificationModule | ""; unread?: boolean; page?: number; size?: number };

const auth = (s: StaffSession) => ({ token: s.accessToken });

export function listNotifications(s: StaffSession, f: NotificationFilters = {}) {
  const q = new URLSearchParams();
  if (f.module) q.set("module", f.module);
  if (f.unread) q.set("unread", "true");
  q.set("page", String(f.page ?? 0));
  q.set("size", String(f.size ?? 20));
  return apiRequest<NotificationPage>(`/notifications?${q}`, auth(s));
}
export const getNotification = (s: StaffSession, id: string) => apiRequest<AppNotification>(`/notifications/${id}`, auth(s));
export const getUnreadCount = (s: StaffSession) => apiRequest<UnreadCount>("/notifications/unread-count", auth(s));
export const markNotificationRead = (s: StaffSession, id: string) =>
  apiRequest<AppNotification>(`/notifications/${id}/read`, { ...auth(s), method: "POST" });
export const markNotificationUnread = (s: StaffSession, id: string) =>
  apiRequest<AppNotification>(`/notifications/${id}/unread`, { ...auth(s), method: "POST" });
export const markAllNotificationsRead = (s: StaffSession, module?: NotificationModule | "") =>
  apiRequest<{ updated: number }>(`/notifications/read-all${module ? `?module=${module}` : ""}`, { ...auth(s), method: "POST" });
