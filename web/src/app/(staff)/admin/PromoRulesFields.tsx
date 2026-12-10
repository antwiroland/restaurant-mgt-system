"use client";

import { useMemo, useState } from "react";
import type { BranchRecord, MenuItemRecord, OrderChannelName } from "@/lib/apiClient";

/** The optional rules on a promo code. Empty lists mean "no restriction". */
export type PromoRulesDraft = {
  startsAt: string;
  perCustomerLimit: string;
  channels: OrderChannelName[];
  branchIds: string[];
  menuItemIds: string[];
  categoryIds: string[];
  customerSpecific: boolean;
  customerPhones: string;
};

export const EMPTY_RULES: PromoRulesDraft = {
  startsAt: "",
  perCustomerLimit: "",
  channels: [],
  branchIds: [],
  menuItemIds: [],
  categoryIds: [],
  customerSpecific: false,
  customerPhones: "",
};

export const CHANNEL_LABEL: Record<OrderChannelName, string> = {
  WEB: "Website",
  MOBILE: "Mobile app",
  POS: "In store (POS)",
  QR: "Table QR",
};

function toggle<T>(list: T[], value: T): T[] {
  return list.includes(value) ? list.filter((v) => v !== value) : [...list, value];
}

export function PromoRulesFields({
  value,
  onChange,
  menuItems,
  branches,
  freeDelivery,
}: {
  value: PromoRulesDraft;
  onChange: (next: PromoRulesDraft) => void;
  menuItems: MenuItemRecord[];
  branches: BranchRecord[];
  freeDelivery: boolean;
}) {
  const [dishQuery, setDishQuery] = useState("");
  const categories = useMemo(() => {
    const seen = new Map<string, string>();
    menuItems.forEach((item) => seen.set(item.categoryId, item.categoryName));
    return [...seen.entries()].map(([id, name]) => ({ id, name })).sort((a, b) => a.name.localeCompare(b.name));
  }, [menuItems]);
  const dishes = useMemo(() => {
    const q = dishQuery.trim().toLowerCase();
    return menuItems
      .filter((item) => value.menuItemIds.includes(item.id) || !q || item.name.toLowerCase().includes(q))
      .slice(0, 40);
  }, [dishQuery, menuItems, value.menuItemIds]);
  const set = (patch: Partial<PromoRulesDraft>) => onChange({ ...value, ...patch });

  return (
    <fieldset className="grid gap-3 rounded-xl border border-line p-3">
      <legend className="px-1 text-sm font-semibold text-ink">Rules (optional)</legend>

      <div className="grid gap-3 md:grid-cols-2">
        <label className="grid gap-2 text-sm text-ink-soft">
          <span>Starts</span>
          <input className="input" type="datetime-local" value={value.startsAt} onChange={(e) => set({ startsAt: e.target.value })} />
        </label>
        <label className="grid gap-2 text-sm text-ink-soft">
          <span>Uses per customer</span>
          <input className="input" inputMode="numeric" placeholder="Unlimited" value={value.perCustomerLimit}
            onChange={(e) => set({ perCustomerLimit: e.target.value.replace(/\D/g, "") })} />
        </label>
      </div>

      <div className="grid gap-2 text-sm text-ink-soft">
        <span>Where it can be used <span className="text-ink-muted">(none ticked = everywhere)</span></span>
        <div className="flex flex-wrap gap-3">
          {(Object.keys(CHANNEL_LABEL) as OrderChannelName[]).map((channel) => (
            <label key={channel} className="flex items-center gap-2 text-ink">
              <input type="checkbox" checked={value.channels.includes(channel)} onChange={() => set({ channels: toggle(value.channels, channel) })} />
              {CHANNEL_LABEL[channel]}
            </label>
          ))}
        </div>
      </div>

      {branches.length > 1 ? (
        <div className="grid gap-2 text-sm text-ink-soft">
          <span>Branches <span className="text-ink-muted">(none ticked = all branches)</span></span>
          <div className="flex flex-wrap gap-3">
            {branches.map((branch) => (
              <label key={branch.id} className="flex items-center gap-2 text-ink">
                <input type="checkbox" checked={value.branchIds.includes(branch.id)} onChange={() => set({ branchIds: toggle(value.branchIds, branch.id) })} />
                {branch.name}
              </label>
            ))}
          </div>
        </div>
      ) : null}

      {freeDelivery ? (
        <p className="text-xs text-ink-muted">Free delivery applies to the whole delivery order, so it cannot be limited to dishes.</p>
      ) : (
        <details className="grid gap-2 text-sm text-ink-soft" open={value.menuItemIds.length + value.categoryIds.length > 0}>
          <summary className="cursor-pointer text-ink">
            Only discount some dishes {value.menuItemIds.length + value.categoryIds.length > 0
              ? `(${value.categoryIds.length} categories, ${value.menuItemIds.length} dishes)` : "(whole order)"}
          </summary>
          <div className="mt-2 flex flex-wrap gap-3">
            {categories.map((category) => (
              <label key={category.id} className="flex items-center gap-2 text-ink">
                <input type="checkbox" checked={value.categoryIds.includes(category.id)}
                  onChange={() => set({ categoryIds: toggle(value.categoryIds, category.id) })} />
                {category.name}
              </label>
            ))}
          </div>
          <input className="input mt-2" placeholder="Search dishes" value={dishQuery} onChange={(e) => setDishQuery(e.target.value)} />
          <div className="grid max-h-48 gap-1 overflow-y-auto">
            {dishes.map((item) => (
              <label key={item.id} className="flex items-center gap-2 text-ink">
                <input type="checkbox" checked={value.menuItemIds.includes(item.id)}
                  onChange={() => set({ menuItemIds: toggle(value.menuItemIds, item.id) })} />
                {item.name} <span className="text-ink-muted">· {item.categoryName}</span>
              </label>
            ))}
          </div>
        </details>
      )}

      <label className="flex items-center gap-2 text-sm text-ink">
        <input type="checkbox" checked={value.customerSpecific} onChange={(e) => set({ customerSpecific: e.target.checked })} />
        Only for specific customers
      </label>
      {value.customerSpecific ? (
        <label className="grid gap-2 text-sm text-ink-soft">
          <span>Customer phone numbers, one per line (they need a customer account)</span>
          <textarea className="input min-h-20 font-mono" placeholder={"024 000 0000\n+233 20 000 0000"} value={value.customerPhones}
            onChange={(e) => set({ customerPhones: e.target.value })} />
        </label>
      ) : null}
    </fieldset>
  );
}

/** One-line summary of a code's rules, for the catalog. */
export function describeRules(promo: {
  startsAt?: string | null;
  perCustomerLimit?: number | null;
  channels?: OrderChannelName[];
  branchIds?: string[];
  menuItemIds?: string[];
  categoryIds?: string[];
  customerSpecific?: boolean;
  customerPhones?: string[];
}, branches: BranchRecord[]): string[] {
  const parts: string[] = [];
  if (promo.startsAt) parts.push(`Starts ${new Date(promo.startsAt).toLocaleString()}`);
  if (promo.perCustomerLimit) parts.push(`${promo.perCustomerLimit}× per customer`);
  if (promo.channels?.length) parts.push(promo.channels.map((c) => CHANNEL_LABEL[c]).join(", ") + " only");
  if (promo.branchIds?.length) {
    parts.push(promo.branchIds.map((id) => branches.find((b) => b.id === id)?.name ?? "branch").join(", ") + " only");
  }
  const scoped = (promo.menuItemIds?.length ?? 0) + (promo.categoryIds?.length ?? 0);
  if (scoped) parts.push(`Selected dishes only (${promo.categoryIds?.length ?? 0} categories, ${promo.menuItemIds?.length ?? 0} dishes)`);
  if (promo.customerSpecific) parts.push(`${promo.customerPhones?.length ?? 0} named customers`);
  return parts;
}
