"use client";

import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { Skeleton } from "@/components/Skeleton";
import { useSettingsOverview } from "@/features/settings/SettingsShell";

/** Opens the first section this user can see. */
export default function SettingsIndexPage() {
  const overview = useSettingsOverview();
  const router = useRouter();
  const first = overview?.sections.find((s) => s.canView)?.key ?? (overview?.canManageAccess ? "access" : undefined);
  useEffect(() => {
    if (first) router.replace(`/settings/${first}`);
  }, [first, router]);
  return first ? <Skeleton className="h-64" /> : null;
}
