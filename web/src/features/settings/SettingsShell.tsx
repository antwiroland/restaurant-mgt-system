"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { createContext, useContext, useEffect, useState, type ReactNode } from "react";
import { Skeleton } from "@/components/Skeleton";
import { ErrorState, PageHeader } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { getSettingsOverview, type SectionAccess, type SettingsOverview } from "@/lib/settingsApi";

/** One line per section in the sidebar. */
export const SECTION_DESCRIPTIONS: Record<string, string> = {
  general: "Name, currency, contact details and opening hours",
  mail: "Outgoing mail server and sender",
  payments: "Payment methods and the Paystack gateway",
  orders: "Online ordering rules, per branch",
  tables: "QR ordering, reservations and table alerts",
  loyalty: "Points earning and redemption",
  hr: "Clock-in, leave and labour rules",
  inventory: "Kitchen stock rules",
  store: "Requisition approval and waybills",
  email: "Notification emails and their wording",
  notifications: "SMS, WhatsApp and push",
  payroll: "Salary payouts and payslips",
  access: "Who can view or change each section",
};

const SettingsAccessContext = createContext<SettingsOverview | null>(null);

export function useSettingsSection(key: string): SectionAccess | undefined {
  return useContext(SettingsAccessContext)?.sections.find((s) => s.key === key);
}

export function useSettingsOverview(): SettingsOverview | null {
  return useContext(SettingsAccessContext);
}

export function SettingsShell({ children }: { children: ReactNode }) {
  const { authenticatedFetch } = useStaffSession();
  const pathname = usePathname();
  const [overview, setOverview] = useState<SettingsOverview | null>(null);
  const [error, setError] = useState("");
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let live = true;
    authenticatedFetch(getSettingsOverview)
      .then((next) => { if (live) { setOverview(next); setError(""); } })
      .catch((err) => { if (live) setError(err instanceof Error ? err.message : "Could not load settings"); });
    return () => { live = false; };
  }, [authenticatedFetch, attempt]);

  const visible = overview?.sections.filter((s) => s.canView) ?? [];
  const links = [
    ...visible.map((s) => ({ key: s.key, label: s.label, sensitive: s.sensitive, readOnly: !s.canManage })),
    ...(overview?.canManageAccess ? [{ key: "access", label: "Access", sensitive: true, readOnly: false }] : []),
  ];

  return (
    <main className="shell">
      <PageHeader eyebrow="Admin" title="Settings" icon="settings"
        description="How the restaurant runs. Changes take effect straight away, without a restart." />
      {error ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /> : null}
      {!overview && !error ? <Skeleton className="h-64" /> : null}
      {overview ? (
        <div className="grid gap-6 lg:grid-cols-[240px_minmax(0,1fr)]">
          <nav aria-label="Settings sections" className="min-w-0 lg:sticky lg:top-4 lg:self-start lg:max-h-[calc(100vh-2rem)] lg:overflow-y-auto">
            <ul className="flex gap-1 overflow-x-auto lg:grid lg:overflow-visible">
              {links.map((link) => {
                const href = `/settings/${link.key}`;
                const active = pathname === href;
                return (
                  <li key={link.key}>
                    <Link href={href} aria-current={active ? "page" : undefined}
                      className={`block whitespace-nowrap rounded-lg px-3 py-2 text-sm lg:whitespace-normal lg:break-words ${active ? "bg-brand-subtle font-semibold text-ink" : "hover:bg-brand-subtle"}`}>
                      <span className="flex items-center justify-between gap-2">
                        {link.label}
                        {link.readOnly ? <span className="text-xs text-ink-muted">view</span> : null}
                      </span>
                      <span className="hidden text-xs leading-snug text-ink-muted lg:block">{SECTION_DESCRIPTIONS[link.key]}</span>
                    </Link>
                  </li>
                );
              })}
            </ul>
            {links.length === 0 ? <p className="text-sm text-ink-muted">You have no access to settings.</p> : null}
          </nav>
          <SettingsAccessContext.Provider value={overview}>
            <div className="min-w-0">{children}</div>
          </SettingsAccessContext.Provider>
        </div>
      ) : null}
    </main>
  );
}
