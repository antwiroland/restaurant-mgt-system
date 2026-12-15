"use client";

import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { EmptyState, ErrorState, PageHeader } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { Pager, TableSkeleton } from "@/features/store/ui";
import {
  getNotification, getUnreadCount, listNotifications, markAllNotificationsRead,
  type AppNotification, type NotificationModule, type NotificationPage, type UnreadCount,
} from "@/lib/notificationsApi";
import { MODULES, groupByTime, moduleLabel } from "./format";
import { NotificationItem } from "./NotificationItem";
import { useNotificationActions } from "./useNotificationActions";

const SIZE = 20;

/** Every notification of the signed-in person, newest first: by module, unread only, grouped by day, paged. */
export function NotificationHistory() {
  const { authenticatedFetch } = useStaffSession();
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const moduleFilter = (params.get("module") ?? "") as NotificationModule | "";
  const unreadOnly = params.get("unread") === "1";
  const page = Math.max(0, Number(params.get("page") ?? 0) || 0);
  const detailId = params.get("id");

  const [data, setData] = useState<NotificationPage | null>(null);
  const [counts, setCounts] = useState<UnreadCount | null>(null);
  const [detail, setDetail] = useState<AppNotification | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState<string | null>(null);

  const set = useCallback((next: { module?: string; unread?: boolean; page?: number; id?: string | null }) => {
    const q = new URLSearchParams(params.toString());
    const apply = (key: string, value: string | null | undefined) => (value ? q.set(key, value) : q.delete(key));
    if ("module" in next) apply("module", next.module);
    if ("unread" in next) apply("unread", next.unread ? "1" : null);
    if ("page" in next) apply("page", next.page ? String(next.page) : null);
    else if ("module" in next || "unread" in next) q.delete("page");
    if ("id" in next) apply("id", next.id);
    const text = q.toString();
    router.replace(text ? `${pathname}?${text}` : pathname, { scroll: false });
  }, [params, pathname, router]);

  const load = useCallback(async () => {
    setError("");
    try {
      const [list, count] = await Promise.all([
        authenticatedFetch((s) => listNotifications(s, { module: moduleFilter, unread: unreadOnly, page, size: SIZE })),
        authenticatedFetch((s) => getUnreadCount(s)),
      ]);
      setData(list);
      setCounts(count);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Notifications could not be loaded");
    }
  }, [authenticatedFetch, moduleFilter, unreadOnly, page]);

  useEffect(() => {
    const t = window.setTimeout(() => void load(), 0);
    return () => window.clearTimeout(t);
  }, [load]);

  useEffect(() => {
    if (!detailId) {
      const t = window.setTimeout(() => setDetail(null), 0);
      return () => window.clearTimeout(t);
    }
    let live = true;
    void authenticatedFetch((s) => getNotification(s, detailId))
      .then((n) => live && setDetail(n))
      .catch(() => live && setDetail(null));
    return () => { live = false; };
  }, [authenticatedFetch, detailId]);

  const { open, toggleRead } = useNotificationActions(() => void load());

  async function run(id: string, action: () => Promise<unknown>) {
    setBusy(id);
    try {
      await action();
    } catch (err) {
      setError(err instanceof Error ? err.message : "That did not work. Please try again");
    } finally {
      setBusy(null);
    }
  }

  const unreadHere = moduleFilter ? counts?.byModule[moduleFilter] ?? 0 : counts?.total ?? 0;

  return (
    <div className="grid gap-5">
      <PageHeader
        eyebrow="Inbox"
        title="Notifications"
        description="Tasks, approvals and updates meant for you. Open one to go straight to its record."
        icon="bell"
        actions={(
          <button type="button" className="btn btn-secondary btn-sm" disabled={!unreadHere || busy === "all"}
            onClick={() => void run("all", async () => { await authenticatedFetch((s) => markAllNotificationsRead(s, moduleFilter)); await load(); })}>
            Mark all {moduleFilter ? moduleLabel(moduleFilter) + " " : ""}read
          </button>
        )}
      />

      <div className="flex flex-wrap items-center gap-2" role="toolbar" aria-label="Filter notifications">
        <button type="button" className={`btn btn-sm ${moduleFilter === "" ? "btn-primary" : "btn-ghost"}`} aria-pressed={moduleFilter === ""} onClick={() => set({ module: "" })}>
          All{counts?.total ? ` (${counts.total})` : ""}
        </button>
        {MODULES.map((m) => {
          const n = counts?.byModule[m.value] ?? 0;
          return (
            <button key={m.value} type="button" className={`btn btn-sm ${moduleFilter === m.value ? "btn-primary" : "btn-ghost"}`}
              aria-pressed={moduleFilter === m.value} onClick={() => set({ module: m.value })}>
              {m.label}{n ? ` (${n})` : ""}
            </button>
          );
        })}
        <label className="ml-auto flex items-center gap-2 text-sm">
          <input type="checkbox" checked={unreadOnly} onChange={(e) => set({ unread: e.target.checked })} />
          Unread only
        </label>
      </div>

      {detail ? (
        <section className="card p-4" aria-label="Notification detail">
          <div className="flex items-start justify-between gap-3">
            <div>
              <p className="text-xs font-semibold uppercase tracking-wide text-ink-muted">{moduleLabel(detail.module)} · {new Date(detail.createdAt).toLocaleString()}</p>
              <h2 className="mt-1 font-display text-lg font-bold">{detail.title}</h2>
            </div>
            <button type="button" className="btn btn-ghost btn-sm" onClick={() => set({ id: null })}>Close</button>
          </div>
          <p className="mt-2 text-sm">{detail.message}</p>
          {detail.readAt ? <p className="mt-2 text-xs text-ink-muted">Read {new Date(detail.readAt).toLocaleString()}</p> : null}
          {detail.actionUrl ? (
            <button type="button" className="btn btn-primary btn-sm mt-3" onClick={() => void open(detail)}>{detail.actionLabel || "Open"}</button>
          ) : null}
        </section>
      ) : null}

      {error ? <ErrorState message={error} onRetry={() => void load()} /> : null}
      {!data && !error ? <TableSkeleton rows={5} /> : null}
      {data && data.items.length === 0 ? (
        <EmptyState icon="bell" title={unreadOnly ? "No unread notifications" : "No notifications yet"}
          description={moduleFilter ? `Nothing from ${moduleLabel(moduleFilter)} here.` : "When something needs you, it will show up here."} />
      ) : null}
      {data && data.items.length > 0 ? (
        <div className="grid gap-4">
          {groupByTime(data.items).map((group) => (
            <section key={group.label} aria-label={group.label}>
              <h2 className="mb-1.5 text-xs font-bold uppercase tracking-wide text-ink-muted">{group.label}</h2>
              <ul className="card grid gap-1 p-2">
                {group.items.map((item) => (
                  <NotificationItem key={item.id} item={item} busy={busy === item.id}
                    onOpen={(n) => void run(n.id, () => open(n))}
                    onToggleRead={(n) => void run(n.id, () => toggleRead(n))} />
                ))}
              </ul>
            </section>
          ))}
          <Pager page={data.page} size={data.size} total={data.total} onPage={(p) => set({ page: p })} />
        </div>
      ) : null}
    </div>
  );
}
