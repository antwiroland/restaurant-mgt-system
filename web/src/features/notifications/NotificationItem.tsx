"use client";

import { Icon } from "@/components/Icon";
import type { AppNotification } from "@/lib/notificationsApi";
import { MODULE_ICON, moduleLabel, relativeTime, safeActionUrl } from "./format";

/** One notification: unread ones are tinted and dotted; the action opens the record (and marks it read). */
export function NotificationItem({ item, onOpen, onToggleRead, busy = false, compact = false }: {
  item: AppNotification;
  onOpen: (item: AppNotification) => void;
  onToggleRead?: (item: AppNotification) => void;
  busy?: boolean;
  compact?: boolean;
}) {
  const url = safeActionUrl(item.actionUrl);
  const urgent = item.priority === "URGENT" || item.priority === "HIGH";
  return (
    <li
      data-testid="notification"
      data-read={item.read ? "true" : "false"}
      className={`flex gap-3 rounded-lg p-2.5 ${item.read ? "" : "bg-brand-subtle/60"}`}
    >
      <span className={`mt-0.5 grid h-8 w-8 shrink-0 place-items-center rounded-full ${urgent ? "bg-danger-subtle text-danger" : "bg-sunken text-ink-soft"}`} aria-hidden>
        <Icon name={MODULE_ICON[item.module] ?? "info"} size={16} />
      </span>
      <div className="min-w-0 flex-1">
        <div className="flex items-start justify-between gap-2">
          <p className={`text-sm ${item.read ? "font-medium text-ink-soft" : "font-semibold text-ink"}`}>
            {!item.read ? <span className="mr-1.5 inline-block h-2 w-2 rounded-full bg-brand align-middle" aria-label="Unread" /> : null}
            {item.title}
          </p>
          <span className="shrink-0 text-[11px] text-ink-muted" title={new Date(item.createdAt).toLocaleString()}>{relativeTime(item.createdAt)}</span>
        </div>
        <p className={`mt-0.5 text-sm text-ink-soft ${compact ? "line-clamp-2" : ""}`}>{item.message}</p>
        <div className="mt-1.5 flex flex-wrap items-center gap-2">
          <span className="text-[11px] font-semibold uppercase tracking-wide text-ink-muted">{moduleLabel(item.module)}</span>
          {url ? (
            <button type="button" className="btn btn-secondary btn-sm" disabled={busy} onClick={() => onOpen(item)}>
              {item.actionLabel || "Open"}
            </button>
          ) : null}
          {onToggleRead ? (
            <button type="button" className="btn btn-ghost btn-sm" disabled={busy} onClick={() => onToggleRead(item)}>
              {item.read ? "Mark unread" : "Mark read"}
            </button>
          ) : null}
        </div>
      </div>
    </li>
  );
}
