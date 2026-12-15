"use client";

import Link from "next/link";
import { useCallback, useEffect, useRef, useState } from "react";
import { Icon } from "@/components/Icon";
import { useStaffSession } from "@/components/SessionProvider";
import { createRealtimeClient, useAccessTokenGetter } from "@/lib/realtime";
import { getUnreadCount, listNotifications, markAllNotificationsRead, type AppNotification } from "@/lib/notificationsApi";
import { NotificationItem } from "./NotificationItem";
import { useNotificationActions } from "./useNotificationActions";

const POLL_MS = 60_000;

/**
 * The staff notification bell: unread count, the latest notifications, mark all read and a link to the history.
 * Updates live on the person's own topic, and polls as a fallback when the socket is down.
 */
export function NotificationBell({ dark = false }: { dark?: boolean }) {
  const { session, authenticatedFetch } = useStaffSession();
  const getToken = useAccessTokenGetter();
  const userId = session?.user.id;
  const [unread, setUnread] = useState(0);
  const [items, setItems] = useState<AppNotification[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const panelRef = useRef<HTMLDivElement>(null);
  const openRef = useRef(open);
  useEffect(() => {
    openRef.current = open;
  }, [open]);

  const loadCount = useCallback(async () => {
    try {
      const count = await authenticatedFetch((s) => getUnreadCount(s));
      setUnread(count.total);
    } catch {
      /* the bell stays as it was when the server cannot be reached */
    }
  }, [authenticatedFetch]);

  const loadList = useCallback(async () => {
    try {
      const page = await authenticatedFetch((s) => listNotifications(s, { size: 8 }));
      setItems(page.items);
      setFailed(false);
    } catch {
      setFailed(true);
    }
  }, [authenticatedFetch]);

  const refresh = useCallback(() => {
    void loadCount();
    if (openRef.current) void loadList();
  }, [loadCount, loadList]);

  // the socket and the poll stay up across token refreshes: they always call the latest refresh
  const refreshRef = useRef(refresh);
  useEffect(() => {
    refreshRef.current = refresh;
  }, [refresh]);

  useEffect(() => {
    if (!userId) return;
    const first = window.setTimeout(() => refreshRef.current(), 0);
    const poll = window.setInterval(() => refreshRef.current(), POLL_MS);
    const client = createRealtimeClient({
      onConnect: () => {
        client.subscribe(`/topic/notifications.${userId}`, () => refreshRef.current());
      },
    }, getToken);
    client.activate();
    return () => {
      window.clearTimeout(first);
      window.clearInterval(poll);
      void client.deactivate();
    };
  }, [userId, getToken]);

  useEffect(() => {
    if (!open) return;
    const onDown = (event: MouseEvent) => {
      if (panelRef.current && !panelRef.current.contains(event.target as Node)) setOpen(false);
    };
    const onKey = (event: KeyboardEvent) => event.key === "Escape" && setOpen(false);
    document.addEventListener("mousedown", onDown);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("mousedown", onDown);
      document.removeEventListener("keydown", onKey);
    };
  }, [open]);

  const { open: openItem } = useNotificationActions(refresh);

  async function readAll() {
    setBusy(true);
    try {
      await authenticatedFetch((s) => markAllNotificationsRead(s));
      await Promise.all([loadCount(), loadList()]);
    } finally {
      setBusy(false);
    }
  }

  function toggle() {
    setOpen((v) => {
      if (!v) void loadList();
      return !v;
    });
  }

  return (
    <div className="relative" ref={panelRef}>
      <button
        type="button"
        className={`btn btn-icon btn-sm relative ${dark ? "btn-ghost text-night-ink hover:bg-night-card" : "btn-ghost"}`}
        aria-label={unread > 0 ? `Notifications, ${unread} unread` : "Notifications"}
        aria-expanded={open}
        onClick={toggle}
      >
        <Icon name="bell" />
        {unread > 0 ? (
          <span data-testid="unread-badge" className="absolute -right-0.5 -top-0.5 grid h-5 min-w-5 place-items-center rounded-full bg-danger px-1 text-[11px] font-bold text-white">
            {unread > 99 ? "99+" : unread}
          </span>
        ) : null}
      </button>
      {open ? (
        <div className="absolute right-0 top-full z-[var(--z-drawer)] mt-2 w-[min(400px,calc(100vw-1.5rem))] rounded-card border border-line bg-surface p-2 text-ink shadow-lg" role="dialog" aria-label="Notifications">
          <div className="flex items-center justify-between px-2 py-1.5">
            <p className="text-xs font-bold uppercase tracking-wide text-ink-muted">Notifications</p>
            <button type="button" className="btn btn-ghost btn-sm" disabled={busy || unread === 0} onClick={() => void readAll()}>Mark all read</button>
          </div>
          <div className="max-h-[60vh] overflow-y-auto">
            {items === null && !failed ? (
              <p className="px-2 py-4 text-sm text-ink-soft">Loading…</p>
            ) : failed ? (
              <p className="px-2 py-4 text-sm text-danger">Notifications could not be loaded. <button type="button" className="underline" onClick={() => void loadList()}>Try again</button></p>
            ) : items && items.length === 0 ? (
              <p className="px-2 py-4 text-sm text-ink-soft">You are all caught up.</p>
            ) : (
              <ul className="grid gap-1">
                {items?.map((item) => (
                  <NotificationItem key={item.id} item={item} compact onOpen={(n) => { setOpen(false); void openItem(n); }} />
                ))}
              </ul>
            )}
          </div>
          <Link href="/notifications" className="btn btn-ghost btn-sm mt-1 w-full justify-center" onClick={() => setOpen(false)}>
            View all notifications
          </Link>
        </div>
      ) : null}
    </div>
  );
}
