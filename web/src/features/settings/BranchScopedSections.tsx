"use client";

import { useEffect, useState, type ReactNode } from "react";
import { ConfirmModal } from "@/components/ConfirmModal";
import { useStaffSession } from "@/components/SessionProvider";
import { getBranches, type BranchRecord } from "@/lib/apiClient";
import {
  getOrderSettings,
  getTableSettings,
  removeOrderOverride,
  removeTableOverride,
  saveOrderSettings,
  saveTableSettings,
  type BranchOverride,
  type OrdersValues,
  type OrdersView,
  type TablesValues,
  type TablesView,
} from "@/lib/settingsApi";
import { ReservationDepositSettings } from "./ReservationDepositSettings";
import { NumberField, Panel, SelectField, SettingsForm, TextField, Toggle } from "./SettingsForm";

/** Which rows the form edits: the organisation (every branch's default) or one branch's overrides. */
function useBranches() {
  const { authenticatedFetch } = useStaffSession();
  const [branches, setBranches] = useState<BranchRecord[]>([]);
  useEffect(() => {
    authenticatedFetch(getBranches).then(setBranches).catch(() => setBranches([]));
  }, [authenticatedFetch]);
  return branches;
}

function ScopePicker({ branches, value, onChange, overrides }: {
  branches: BranchRecord[]; value: string; onChange: (branchId: string) => void; overrides: BranchOverride[];
}) {
  const overridden = new Set(overrides.map((o) => o.branchId));
  return (
    <div className="panel grid gap-2">
      <label className="field max-w-md">
        <span className="field-label">Settings for</span>
        <select className="input" value={value} onChange={(e) => onChange(e.target.value)}>
          <option value="">All branches (organisation default)</option>
          {branches.map((b) => (
            <option key={b.id} value={b.id}>{b.name}{overridden.has(b.id) ? " (has its own settings)" : ""}</option>
          ))}
        </select>
      </label>
      <p className="field-hint">
        A branch uses the organisation value unless it sets its own. A branch value always wins over the organisation&apos;s.
        {overrides.length ? ` Branches with their own settings: ${overrides.map((o) => o.branchName).join(", ")}.` : ""}
      </p>
    </div>
  );
}

/** On/off for an organisation row; on a branch row, also "same as organisation" (null). */
function BoolSetting({ label, hint, value, inherited, branch, disabled, onChange }: {
  label: string; hint?: ReactNode; value: boolean | null; inherited: boolean | null; branch: boolean; disabled: boolean;
  onChange: (value: boolean | null) => void;
}) {
  if (!branch) return <Toggle label={label} hint={hint} checked={value ?? false} disabled={disabled} onChange={onChange} />;
  const current = value === null ? "inherit" : value ? "on" : "off";
  return (
    <SelectField label={label} hint={typeof hint === "string" ? hint : undefined} value={current} disabled={disabled}
      onChange={(v) => onChange(v === "inherit" ? null : v === "on")}
      options={[
        { value: "inherit", label: `Same as organisation (${inherited ? "on" : "off"})` },
        { value: "on", label: "On for this branch" },
        { value: "off", label: "Off for this branch" },
      ]} />
  );
}

/** A number; on a branch row, empty means "same as organisation". */
function NumberSetting({ label, hint, value, inherited, branch, disabled, onChange, min, max, step, suffix }: {
  label: string; hint?: string; value: number | null; inherited: number | null; branch: boolean; disabled: boolean;
  onChange: (value: number | null) => void; min?: number; max?: number; step?: number | "any"; suffix?: string;
}) {
  if (!branch) return <NumberField label={label} hint={hint} value={value} min={min} max={max} step={step} suffix={suffix} disabled={disabled} onChange={onChange} />;
  return (
    <label className="field">
      <span className="field-label">{label}</span>
      <span className="flex items-center gap-2">
        <input className="input" type="number" min={min} max={max} step={step} disabled={disabled} value={value ?? ""}
          placeholder={`Same as organisation (${inherited ?? "-"})`}
          onChange={(e) => onChange(e.target.value === "" ? null : Number(e.target.value))} />
        {suffix ? <span className="text-sm text-ink-muted">{suffix}</span> : null}
      </span>
      <span className="field-hint">{hint ? `${hint} ` : ""}Leave empty to use the organisation value.</span>
    </label>
  );
}

function RemoveOverride({ branchName, onRemove }: { branchName: string; onRemove: () => Promise<void> }) {
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  return (
    <>
      <button type="button" className="btn btn-secondary btn-md" onClick={() => setOpen(true)}>Use organisation settings</button>
      <ConfirmModal open={open} title={`Remove ${branchName}'s own settings?`} busy={busy}
        message={`${branchName} will follow the organisation values again.`} confirmLabel="Remove"
        onClose={() => setOpen(false)}
        onConfirm={() => { setBusy(true); void onRemove().finally(() => { setBusy(false); setOpen(false); }); }} />
    </>
  );
}

// ============================================================================================== orders

export function OrdersSection({ canManage }: { canManage: boolean }) {
  const { authenticatedFetch } = useStaffSession();
  const branches = useBranches();
  const [branchId, setBranchId] = useState("");
  const [overrides, setOverrides] = useState<BranchOverride[]>([]);
  const [nonce, setNonce] = useState(0);
  const branch = branchId !== "";
  const branchName = branches.find((b) => b.id === branchId)?.name ?? "This branch";

  return (
    <div className="grid gap-5">
      <ScopePicker branches={branches} value={branchId} onChange={setBranchId} overrides={overrides} />
      <SettingsForm<OrdersView, OrdersValues>
        loadKey={`${branchId}:${nonce}`}
        load={(s) => getOrderSettings(s, branchId || null)}
        toDraft={(v) => v.values}
        save={(s, d, v) => saveOrderSettings(s, branch
          ? { branchId, acceptingOnlineOrders: d.acceptingOnlineOrders, pausedMessage: d.pausedMessage, pickupEnabled: d.pickupEnabled,
            deliveryEnabled: d.deliveryEnabled, minimumOrderAmount: d.minimumOrderAmount, customerCanCancelPending: d.customerCanCancelPending,
            version: v.meta.version }
          : { ...d, branchId: null, version: v.meta.version })}
        onLoaded={(v) => setOverrides(v.overrides)}
        canManage={canManage}
        confirm={(d, v) => v.values.acceptingOnlineOrders !== false && d.acceptingOnlineOrders === false
          ? { title: "Pause online orders?", message: `Customers ${branch ? `ordering from ${branchName}` : "everywhere"} will see the pause message and cannot order in the app or on the website until you turn ordering back on.`, danger: true }
          : null}
        extraActions={() => branch && canManage && overrides.some((o) => o.branchId === branchId) ? (
          <RemoveOverride branchName={branchName} onRemove={async () => {
            const next = await authenticatedFetch((s) => removeOrderOverride(s, branchId));
            setOverrides(next.overrides);
            setNonce((n) => n + 1);
          }} />
        ) : null}
      >
        {(d, set, { view, disabled }) => {
          const e = view.effective;
          return (
            <>
              <Panel title="Online ordering" description="Applies to orders customers place in the app or on the website. Staff orders at the POS are never blocked.">
                <BoolSetting label="Accept online orders" branch={branch} value={d.acceptingOnlineOrders} inherited={e.acceptingOnlineOrders as boolean}
                  disabled={disabled} onChange={(acceptingOnlineOrders) => set({ acceptingOnlineOrders })}
                  hint="Turn off to pause ordering, e.g. when the kitchen is overloaded." />
                <TextField label="Message shown while paused" value={d.pausedMessage ?? ""} disabled={disabled} maxLength={300}
                  placeholder={branch && e.pausedMessage ? `Same as organisation: ${e.pausedMessage}` : "We are not taking online orders right now."}
                  onChange={(pausedMessage) => set({ pausedMessage: pausedMessage.trim() === "" ? null : pausedMessage })} />
                <BoolSetting label="Pickup orders" branch={branch} value={d.pickupEnabled} inherited={e.pickupEnabled as boolean}
                  disabled={disabled} onChange={(pickupEnabled) => set({ pickupEnabled })} />
                <BoolSetting label="Delivery orders" branch={branch} value={d.deliveryEnabled} inherited={e.deliveryEnabled as boolean}
                  disabled={disabled} onChange={(deliveryEnabled) => set({ deliveryEnabled })} />
                <NumberSetting label="Minimum order (before discounts)" branch={branch} value={d.minimumOrderAmount} inherited={e.minimumOrderAmount as number}
                  min={0} step="any" disabled={disabled} onChange={(minimumOrderAmount) => set({ minimumOrderAmount })} hint="0 means no minimum." />
                <BoolSetting label="Customers can cancel orders the kitchen has not started" branch={branch} value={d.customerCanCancelPending}
                  inherited={e.customerCanCancelPending as boolean} disabled={disabled} onChange={(customerCanCancelPending) => set({ customerCanCancelPending })} />
              </Panel>
              {!branch ? (
                <Panel title="Timing and routing" description="Organisation-wide.">
                  <div className="grid gap-4 sm:grid-cols-3">
                    <NumberField label="Cancel unpaid pickup orders after" suffix="min" value={d.unpaidPickupExpiryMinutes} min={5} max={1440}
                      disabled={disabled} onChange={(unpaidPickupExpiryMinutes) => set({ unpaidPickupExpiryMinutes })}
                      hint="Pickup is paid before it reaches the kitchen." />
                    <NumberField label="Close idle group orders after" suffix="hours" value={d.groupOrderIdleExpiryHours} min={1} max={168}
                      disabled={disabled} onChange={(groupOrderIdleExpiryHours) => set({ groupOrderIdleExpiryHours })} />
                    <NumberField label="Customers can rate an order for" suffix="days" value={d.feedbackWindowDays} min={1} max={90}
                      disabled={disabled} onChange={(feedbackWindowDays) => set({ feedbackWindowDays })} />
                  </div>
                  <SelectField label="Default branch for online orders" value={d.defaultBranchId ?? ""} disabled={disabled}
                    onChange={(id) => set({ defaultBranchId: id === "" ? null : id })}
                    hint="Used when an order gets no branch from the customer's choice or delivery zone."
                    options={[{ value: "", label: "None (the only branch, if there is one)" }, ...branches.map((b) => ({ value: b.id, label: b.name }))]} />
                </Panel>
              ) : null}
            </>
          );
        }}
      </SettingsForm>
    </div>
  );
}

// ============================================================================================== tables

export function TablesSection({ canManage }: { canManage: boolean }) {
  const { authenticatedFetch } = useStaffSession();
  const branches = useBranches();
  const [branchId, setBranchId] = useState("");
  const [overrides, setOverrides] = useState<BranchOverride[]>([]);
  const [nonce, setNonce] = useState(0);
  const branch = branchId !== "";
  const branchName = branches.find((b) => b.id === branchId)?.name ?? "This branch";

  return (
    <div className="grid gap-5">
      <ScopePicker branches={branches} value={branchId} onChange={setBranchId} overrides={overrides} />
      <SettingsForm<TablesView, TablesValues>
        loadKey={`${branchId}:${nonce}`}
        load={(s) => getTableSettings(s, branchId || null)}
        toDraft={(v) => v.values}
        save={(s, d, v) => saveTableSettings(s, { ...d, branchId: branchId || null, version: v.meta.version })}
        onLoaded={(v) => setOverrides(v.overrides)}
        canManage={canManage}
        confirm={(d, v) => (v.values.qrOrderingEnabled !== false && d.qrOrderingEnabled === false)
          ? { title: "Turn off ordering from the table?", message: "Guests scanning a table QR code will not be able to order; staff take their orders instead." }
          : (v.values.onlineReservationsEnabled !== false && d.onlineReservationsEnabled === false)
            ? { title: "Close online reservations?", message: "Customers will be asked to phone to book. Existing bookings are not affected." }
            : null}
        extraActions={() => branch && canManage && overrides.some((o) => o.branchId === branchId) ? (
          <RemoveOverride branchName={branchName} onRemove={async () => {
            const next = await authenticatedFetch((s) => removeTableOverride(s, branchId));
            setOverrides(next.overrides);
            setNonce((n) => n + 1);
          }} />
        ) : null}
      >
        {(d, set, { view, disabled }) => {
          const e = view.effective;
          return (
            <>
              <Panel title="Guests and bookings">
                <BoolSetting label="Guests can order by scanning the table QR code" branch={branch} value={d.qrOrderingEnabled}
                  inherited={e.qrOrderingEnabled} disabled={disabled} onChange={(qrOrderingEnabled) => set({ qrOrderingEnabled })} />
                <BoolSetting label="Customers can book tables online" branch={branch} value={d.onlineReservationsEnabled}
                  inherited={e.onlineReservationsEnabled} disabled={disabled} onChange={(onlineReservationsEnabled) => set({ onlineReservationsEnabled })} />
                <div className="grid gap-4 sm:grid-cols-2">
                  <NumberSetting label="Hold a booked table from" suffix="min before" branch={branch} value={d.reservationHoldBeforeMinutes}
                    inherited={e.reservationHoldBeforeMinutes} min={0} max={720} disabled={disabled}
                    onChange={(reservationHoldBeforeMinutes) => set({ reservationHoldBeforeMinutes })} hint="The table shows as Reserved so staff can set it." />
                  <NumberSetting label="Release a no-show's table after" suffix="min" branch={branch} value={d.reservationNoShowAfterMinutes}
                    inherited={e.reservationNoShowAfterMinutes} min={5} max={720} disabled={disabled}
                    onChange={(reservationNoShowAfterMinutes) => set({ reservationNoShowAfterMinutes })} />
                </div>
              </Panel>
              <Panel title="Unpaid table alerts" description="When floor staff are told to go to a table with the bill.">
                <div className="grid gap-4 sm:grid-cols-2">
                  <NumberSetting label="Everything served but unpaid for" suffix="min" branch={branch} value={d.servedUnpaidAlertMinutes}
                    inherited={e.servedUnpaidAlertMinutes} min={1} max={600} disabled={disabled}
                    onChange={(servedUnpaidAlertMinutes) => set({ servedUnpaidAlertMinutes })} />
                  <NumberSetting label="Bill requested and waiting for" suffix="min" branch={branch} value={d.billWaitingAlertMinutes}
                    inherited={e.billWaitingAlertMinutes} min={1} max={600} disabled={disabled}
                    onChange={(billWaitingAlertMinutes) => set({ billWaitingAlertMinutes })} />
                </div>
              </Panel>
            </>
          );
        }}
      </SettingsForm>
      <ReservationDepositSettings branches={branches} />
    </div>
  );
}
