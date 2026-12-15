"use client";

import { useRouter } from "next/navigation";
import { useCallback } from "react";
import { useStaffSession } from "@/components/SessionProvider";
import { markNotificationRead, markNotificationUnread, type AppNotification } from "@/lib/notificationsApi";
import { safeActionUrl } from "./format";

/** Opening a notification marks it read and goes to its record; the page there checks the person's access itself. */
export function useNotificationActions(onChanged: () => void) {
  const router = useRouter();
  const { authenticatedFetch } = useStaffSession();

  const open = useCallback(async (item: AppNotification) => {
    const url = safeActionUrl(item.actionUrl);
    if (!item.read) {
      try {
        await authenticatedFetch((s) => markNotificationRead(s, item.id));
      } catch {
        /* still open the record: the read mark is not worth blocking it */
      }
      onChanged();
    }
    if (url) router.push(url);
  }, [authenticatedFetch, onChanged, router]);

  const toggleRead = useCallback(async (item: AppNotification) => {
    await authenticatedFetch((s) => (item.read ? markNotificationUnread(s, item.id) : markNotificationRead(s, item.id)));
    onChanged();
  }, [authenticatedFetch, onChanged]);

  return { open, toggleRead };
}
