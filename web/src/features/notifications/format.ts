import type { IconName } from "@/components/Icon";
import type { AppNotification, NotificationModule } from "@/lib/notificationsApi";

export const MODULES: { value: NotificationModule; label: string }[] = [
  { value: "HR", label: "HR" },
  { value: "PAYROLL", label: "Payroll" },
  { value: "STORE", label: "Store" },
  { value: "KITCHEN", label: "Kitchen" },
  { value: "MANAGEMENT", label: "Approvals" },
  { value: "GENERAL", label: "General" },
];

export const MODULE_ICON: Record<NotificationModule, IconName> = {
  HR: "users",
  PAYROLL: "cash",
  STORE: "box",
  KITCHEN: "chef",
  MANAGEMENT: "clipboard",
  GENERAL: "info",
};

export function moduleLabel(module: NotificationModule): string {
  return MODULES.find((m) => m.value === module)?.label ?? module;
}

/** "Today", "Yesterday", "Earlier this week", "Earlier": the groups of the notification list. */
export function timeGroup(iso: string, now: Date = new Date()): string {
  const day = new Date(iso);
  const start = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const t = new Date(day.getFullYear(), day.getMonth(), day.getDate()).getTime();
  const days = Math.round((start - t) / 86_400_000);
  if (days <= 0) return "Today";
  if (days === 1) return "Yesterday";
  if (days < 7) return "Earlier this week";
  return "Earlier";
}

export function groupByTime(items: AppNotification[], now: Date = new Date()): { label: string; items: AppNotification[] }[] {
  const groups: { label: string; items: AppNotification[] }[] = [];
  for (const item of items) {
    const label = timeGroup(item.createdAt, now);
    const last = groups[groups.length - 1];
    if (last && last.label === label) last.items.push(item);
    else groups.push({ label, items: [item] });
  }
  return groups;
}

export function relativeTime(iso: string, now: Date = new Date()): string {
  const minutes = Math.max(0, Math.round((now.getTime() - new Date(iso).getTime()) / 60_000));
  if (minutes < 1) return "just now";
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return `${hours} h ago`;
  return new Date(iso).toLocaleDateString(undefined, { day: "numeric", month: "short" });
}

/** Only links inside the staff app are followed: a stored action URL never sends anyone off-site. */
export function safeActionUrl(url?: string | null): string | null {
  if (!url || !url.startsWith("/") || url.startsWith("//")) return null;
  return url;
}
