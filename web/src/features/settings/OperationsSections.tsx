"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { useStaffSession } from "@/components/SessionProvider";
import { getBranches, type BranchRecord } from "@/lib/apiClient";
import {
  getHrSettings,
  getInventorySettings,
  getLoyaltySettings,
  getPayrollSettings,
  saveHrSettings,
  saveInventorySettings,
  saveLoyaltySettings,
  savePayrollSettings,
  type HrView,
  type InventoryView,
  type LoyaltyView,
  type PayrollView,
} from "@/lib/settingsApi";
import { useHrAccess } from "@/features/hr/HrAccessContext";
import { AttendanceRulesPanel } from "@/features/hr/attendance/AttendancePanels";
import { PayrollRulesPanel } from "@/features/hr/payroll/PayrollRulesPanel";
import { PolicyPanel } from "@/features/hr/schedule/SchedulePanels";
import { OvertimeRulesPanel } from "@/features/hr/timesheets/OvertimePanels";
import { NumberField, Panel, SelectField, SettingsForm, Toggle } from "./SettingsForm";

// ============================================================================================== loyalty

const ORDER_TYPES = [
  { value: "DINE_IN", label: "Dine-in" },
  { value: "PICKUP", label: "Pickup" },
  { value: "DELIVERY", label: "Delivery" },
];

type LoyaltyDraft = Omit<LoyaltyView, "currency" | "meta" | "pointsPerUnit" | "pointValue" | "minRedeemPoints" | "maxRedeemPercent"> & {
  pointsPerUnit: number | null; pointValue: number | null; minRedeemPoints: number | null; maxRedeemPercent: number | null;
};
const loyaltyDraft = (v: LoyaltyView): LoyaltyDraft => ({
  enabled: v.enabled, pointsPerUnit: v.pointsPerUnit, pointValue: v.pointValue, minRedeemPoints: v.minRedeemPoints,
  maxRedeemPercent: v.maxRedeemPercent, eligibleOrderTypes: v.eligibleOrderTypes, notifyOnEarn: v.notifyOnEarn,
});

export function LoyaltySection({ canManage }: { canManage: boolean }) {
  return (
    <SettingsForm<LoyaltyView, LoyaltyDraft>
      load={getLoyaltySettings}
      toDraft={loyaltyDraft}
      save={(s, d, v) => saveLoyaltySettings(s, {
        enabled: d.enabled, pointsPerUnit: d.pointsPerUnit ?? 0, pointValue: d.pointValue ?? 0, minRedeemPoints: d.minRedeemPoints ?? 0,
        maxRedeemPercent: d.maxRedeemPercent ?? 0, eligibleOrderTypes: d.eligibleOrderTypes, notifyOnEarn: d.notifyOnEarn, version: v.meta.version,
      })}
      canManage={canManage}
      validate={(d) => {
        if (d.pointValue === null || d.pointValue <= 0) return "Each point must be worth something.";
        if (d.enabled && d.eligibleOrderTypes.length === 0) return "Choose at least one kind of order that earns points.";
        return null;
      }}
      confirm={(d, v) => v.enabled && !d.enabled
        ? { title: "Switch the loyalty programme off?", message: "Customers stop earning and cannot redeem points. Balances are kept and come back when you switch it on again.", danger: true }
        : d.pointValue !== v.pointValue
          ? { title: "Change what a point is worth?", message: "Every customer's existing points will be worth the new amount at their next redemption." }
          : null}
    >
      {(d, set, { view, disabled }) => (
        <>
          <Panel title="Programme">
            <Toggle label="Loyalty programme on" checked={d.enabled} disabled={disabled} onChange={(enabled) => set({ enabled })}
              hint="Customers with an account earn points on paid orders and spend them as a discount." />
            <Toggle label="Tell customers when they earn points" checked={d.notifyOnEarn} disabled={disabled} onChange={(notifyOnEarn) => set({ notifyOnEarn })}
              hint="A push notification to the customer's phone." />
          </Panel>
          <Panel title="Earning" description={`Points are earned on the amount paid, in ${view.currency}.`}>
            <NumberField label={`Points per 1 ${view.currency} spent`} value={d.pointsPerUnit} min={0} max={1000} disabled={disabled}
              onChange={(pointsPerUnit) => set({ pointsPerUnit })} />
            <fieldset className="grid gap-2">
              <legend className="field-label">Orders that earn points</legend>
              <div className="flex flex-wrap gap-4">
                {ORDER_TYPES.map((t) => (
                  <label key={t.value} className="flex items-center gap-2">
                    <input type="checkbox" disabled={disabled} checked={d.eligibleOrderTypes.includes(t.value)}
                      onChange={(e) => set({ eligibleOrderTypes: e.target.checked ? [...d.eligibleOrderTypes, t.value] : d.eligibleOrderTypes.filter((x) => x !== t.value) })} />
                    {t.label}
                  </label>
                ))}
              </div>
            </fieldset>
          </Panel>
          <Panel title="Redeeming">
            <div className="grid gap-4 sm:grid-cols-3">
              <NumberField label="Value of one point" suffix={view.currency} value={d.pointValue} min={0.0001} step="any" disabled={disabled}
                onChange={(pointValue) => set({ pointValue })} />
              <NumberField label="Fewest points per redemption" value={d.minRedeemPoints} min={0} disabled={disabled}
                onChange={(minRedeemPoints) => set({ minRedeemPoints })} />
              <NumberField label="Most of an order paid with points" suffix="%" value={d.maxRedeemPercent} min={0} max={100} disabled={disabled}
                onChange={(maxRedeemPercent) => set({ maxRedeemPercent })} />
            </div>
          </Panel>
        </>
      )}
    </SettingsForm>
  );
}

// ============================================================================================== HR

const DAYS = ["MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"];
type HrDraft = { clockPinMaxAttempts: number | null; clockPinLockoutMinutes: number | null; leaveNonWorkingDays: string[] };

function BranchSelect({ branches, value, onChange }: { branches: BranchRecord[]; value: string; onChange: (id: string) => void }) {
  return (
    <SelectField label="Branch" value={value} onChange={onChange}
      hint="Rules saved for the organisation apply to every branch that has none of its own."
      options={branches.map((b) => ({ value: b.id, label: b.name }))} />
  );
}

function useBranchList() {
  const { authenticatedFetch } = useStaffSession();
  const [branches, setBranches] = useState<BranchRecord[]>([]);
  useEffect(() => {
    authenticatedFetch(getBranches).then(setBranches).catch(() => setBranches([]));
  }, [authenticatedFetch]);
  return branches;
}

export function HrSection({ canManage }: { canManage: boolean }) {
  const branches = useBranchList();
  const [branchId, setBranchId] = useState("");
  const { can } = useHrAccess();
  const branch = branches.find((b) => b.id === branchId) ?? branches[0];
  const canSeeRules = can("hr.settings.manage", "hr.attendance.view", "hr.schedule.view", "hr.timesheet.review");

  return (
    <div className="grid gap-5">
      <SettingsForm<HrView, HrDraft>
        load={getHrSettings}
        toDraft={(v) => ({ clockPinMaxAttempts: v.clockPinMaxAttempts, clockPinLockoutMinutes: v.clockPinLockoutMinutes, leaveNonWorkingDays: v.leaveNonWorkingDays })}
        save={(s, d, v) => saveHrSettings(s, {
          clockPinMaxAttempts: d.clockPinMaxAttempts ?? 5, clockPinLockoutMinutes: d.clockPinLockoutMinutes ?? 15,
          leaveNonWorkingDays: d.leaveNonWorkingDays, version: v.meta.version,
        })}
        canManage={canManage}
        validate={(d) => d.leaveNonWorkingDays.length === DAYS.length ? "At least one day of the week must be a working day." : null}
        confirm={(d, v) => JSON.stringify([...d.leaveNonWorkingDays].sort()) !== JSON.stringify([...v.leaveNonWorkingDays].sort())
          ? { title: "Change the non-working days?", message: "Leave requested from now on is counted with the new days. Approved leave is not recalculated." }
          : null}
      >
        {(d, set, { disabled }) => (
          <>
            <Panel title="Clock-in PIN" description="Staff clock in at the POS terminal with a personal PIN.">
              <div className="grid gap-4 sm:grid-cols-2">
                <NumberField label="Wrong PINs before the PIN locks" value={d.clockPinMaxAttempts} min={3} max={20} disabled={disabled}
                  onChange={(clockPinMaxAttempts) => set({ clockPinMaxAttempts })} />
                <NumberField label="Lock for" suffix="minutes" value={d.clockPinLockoutMinutes} min={1} max={1440} disabled={disabled}
                  onChange={(clockPinLockoutMinutes) => set({ clockPinLockoutMinutes })} />
              </div>
            </Panel>
            <Panel title="Leave" description="Days not counted when a leave type counts working days (public holidays are skipped too).">
              <div className="flex flex-wrap gap-4">
                {DAYS.map((day) => (
                  <label key={day} className="flex items-center gap-2">
                    <input type="checkbox" disabled={disabled} checked={d.leaveNonWorkingDays.includes(day)}
                      onChange={(e) => set({ leaveNonWorkingDays: e.target.checked ? [...d.leaveNonWorkingDays, day] : d.leaveNonWorkingDays.filter((x) => x !== day) })} />
                    {day.charAt(0) + day.slice(1).toLowerCase()}
                  </label>
                ))}
              </div>
            </Panel>
          </>
        )}
      </SettingsForm>

      {canSeeRules && branch ? (
        <>
          <section className="panel grid gap-3">
            <h2 className="heading-md">Attendance, scheduling and overtime rules</h2>
            <p className="text-sm text-ink-muted">Saved for the organisation or for one branch. Changing them needs the HR settings permission.</p>
            <div className="max-w-sm"><BranchSelect branches={branches} value={branch.id} onChange={setBranchId} /></div>
          </section>
          <section className="panel"><AttendanceRulesPanel branchId={branch.id} branchName={branch.name} /></section>
          <section className="panel"><PolicyPanel branchId={branch.id} branchName={branch.name} /></section>
          <section className="panel"><OvertimeRulesPanel branchId={branch.id} /></section>
        </>
      ) : null}
    </div>
  );
}

// ============================================================================================== inventory

export function InventorySection({ canManage }: { canManage: boolean }) {
  return (
    <div className="grid gap-5">
      <SettingsForm<InventoryView, { blockWhenInsufficient: boolean }>
        load={getInventorySettings}
        toDraft={(v) => ({ blockWhenInsufficient: v.blockWhenInsufficient })}
        save={(s, d, v) => saveInventorySettings(s, { blockWhenInsufficient: d.blockWhenInsufficient, version: v.meta.version })}
        canManage={canManage}
        confirm={(d, v) => v.blockWhenInsufficient && !d.blockWhenInsufficient
          ? { title: "Allow orders without enough stock?", message: "Dishes will keep selling when recipes say the ingredients have run out; stock can go below zero." }
          : null}
      >
        {(d, set, { disabled }) => (
          <Panel title="Kitchen stock" description="Ingredient stock is taken from each dish's recipe when it is ordered.">
            <Toggle label="Refuse orders when ingredients run out" checked={d.blockWhenInsufficient} disabled={disabled}
              onChange={(blockWhenInsufficient) => set({ blockWhenInsufficient })}
              hint="Off: the order goes through and the shortfall is recorded." />
          </Panel>
        )}
      </SettingsForm>
      <p className="text-sm text-ink-muted">
        Low-stock alerts are switched on or off under <Link className="font-semibold underline" href="/settings/notifications">Notifications</Link>.
        Stores, units and categories are set up in <Link className="font-semibold underline" href="/store/setup">Store Setup</Link>.
      </p>
    </div>
  );
}

// ============================================================================================== payroll

type PayrollDraft = { disbursementProvider: PayrollView["disbursementProvider"]; payoutCheckAfterMinutes: number | null; notifyPayslips: boolean };

export function PayrollSection({ canManage }: { canManage: boolean }) {
  const { can } = useHrAccess();
  return (
    <div className="grid gap-5">
      <SettingsForm<PayrollView, PayrollDraft>
        load={getPayrollSettings}
        toDraft={(v) => ({ disbursementProvider: v.disbursementProvider, payoutCheckAfterMinutes: v.payoutCheckAfterMinutes, notifyPayslips: v.notifyPayslips })}
        save={(s, d, v) => savePayrollSettings(s, {
          disbursementProvider: d.disbursementProvider, payoutCheckAfterMinutes: d.payoutCheckAfterMinutes ?? 5, notifyPayslips: d.notifyPayslips,
          version: v.meta.version,
        })}
        canManage={canManage}
        validate={(d, v) => d.disbursementProvider === "PAYSTACK" && !v.paystackReady
          ? "Paystack payouts need the Paystack secret key in Settings > Payments first." : null}
        confirm={(d, v) => d.disbursementProvider !== v.disbursementProvider
          ? d.disbursementProvider === "PAYSTACK"
            ? { title: "Send salaries through Paystack?", message: "Approved payout batches will transfer real money from your Paystack balance. Each batch still needs approval before anything is sent.", danger: true }
            : { title: "Stop sending payouts?", message: "Batches can still be prepared and approved, but salaries must be paid outside the system and recorded." }
          : null}
      >
        {(d, set, { view, disabled }) => (
          <>
            <Panel title="Salary payouts">
              <SelectField label="Payout provider" value={d.disbursementProvider} disabled={disabled}
                onChange={(disbursementProvider) => set({ disbursementProvider })}
                hint={view.paystackReady ? "Uses the Paystack key from Settings > Payments." : "No Paystack key yet: add one in Settings > Payments to send payouts."}
                options={[{ value: "NONE", label: "None (pay outside the system)" }, { value: "PAYSTACK", label: "Paystack transfers" }]} />
              <NumberField label="Check unconfirmed payouts after" suffix="minutes" value={d.payoutCheckAfterMinutes} min={1} max={1440} disabled={disabled}
                onChange={(payoutCheckAfterMinutes) => set({ payoutCheckAfterMinutes })}
                hint="The provider is asked for the real status; a payout is never resent automatically." />
            </Panel>
            <Panel title="Payslips">
              <Toggle label="Tell employees when their payslip is ready" checked={d.notifyPayslips} disabled={disabled}
                onChange={(notifyPayslips) => set({ notifyPayslips })} hint="By push notification and email (Settings > Email templates)." />
            </Panel>
          </>
        )}
      </SettingsForm>
      {can("hr.payroll.view", "hr.payroll.process", "hr.settings.manage") ? (
        <section className="panel grid gap-3">
          <h2 className="heading-md">Pay rules</h2>
          <PayrollRulesPanel />
        </section>
      ) : null}
    </div>
  );
}
