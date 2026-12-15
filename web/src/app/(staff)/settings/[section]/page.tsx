"use client";

import { useParams } from "next/navigation";
import type { ComponentType } from "react";
import { EmptyState } from "@/components/ui";
import { OrdersSection, TablesSection } from "@/features/settings/BranchScopedSections";
import { GeneralSection } from "@/features/settings/GeneralSection";
import { MailSection, PaymentsSection } from "@/features/settings/MailPaymentsSections";
import { AccessSection } from "@/features/settings/AccessSection";
import { EmailSection, NotificationsSection } from "@/features/settings/MessagingSections";
import { HrSection, InventorySection, LoyaltySection, PayrollSection, StoreSection } from "@/features/settings/OperationsSections";
import { SECTION_DESCRIPTIONS, useSettingsOverview, useSettingsSection } from "@/features/settings/SettingsShell";

const SECTIONS: Record<string, ComponentType<{ canManage: boolean }>> = {
  general: GeneralSection,
  mail: MailSection,
  payments: PaymentsSection,
  orders: OrdersSection,
  tables: TablesSection,
  loyalty: LoyaltySection,
  hr: HrSection,
  inventory: InventorySection,
  store: StoreSection,
  email: EmailSection,
  notifications: NotificationsSection,
  payroll: PayrollSection,
};

export default function SettingsSectionPage() {
  const { section } = useParams<{ section: string }>();
  const overview = useSettingsOverview();
  const access = useSettingsSection(section);

  if (section === "access") {
    return overview?.canManageAccess
      ? <><SectionTitle title="Access" description={SECTION_DESCRIPTIONS.access} /><AccessSection /></>
      : <NoAccess />;
  }
  const Section = SECTIONS[section];
  if (!Section) return <EmptyState icon="settings" title="No such settings section" description="Choose a section from the list." />;
  if (!access?.canView) return <NoAccess />;
  return (
    <>
      <SectionTitle title={access.label} description={SECTION_DESCRIPTIONS[section]} sensitive={access.sensitive} />
      <Section canManage={access.canManage} />
    </>
  );
}

function SectionTitle({ title, description, sensitive }: { title: string; description?: string; sensitive?: boolean }) {
  return (
    <div className="mb-4 grid gap-1">
      <h2 className="heading-lg flex items-center gap-2">{title}{sensitive ? <span className="badge badge-neutral">Restricted</span> : null}</h2>
      {description ? <p className="text-sm text-ink-muted">{description}</p> : null}
    </div>
  );
}

function NoAccess() {
  return <EmptyState icon="shield" title="You don't have access to these settings" description="Ask an administrator if you need them." />;
}
