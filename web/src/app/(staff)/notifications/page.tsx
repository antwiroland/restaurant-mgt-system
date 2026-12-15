"use client";

import { Suspense } from "react";
import { TableSkeleton } from "@/features/store/ui";
import { NotificationHistory } from "@/features/notifications/NotificationHistory";

export default function NotificationsPage() {
  return (
    <Suspense fallback={<TableSkeleton />}>
      <NotificationHistory />
    </Suspense>
  );
}
