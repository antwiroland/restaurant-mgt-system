"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import { Modal } from "@/components/Modal";
import { Spinner } from "@/components/Spinner";
import { useStaffSession } from "@/components/SessionProvider";
import {
  editOrderItems,
  errorStatus,
  getMenuItemModifiers,
  getMenuItems,
  previewOrderEdit,
  verifyManagerPin,
  type MenuItemRecord,
  type MenuModifierGroupRecord,
  type OrderEditResult,
  type OrderRecord,
} from "@/lib/apiClient";
import { formatMoney } from "@/lib/brand";
import {
  approvalLikely,
  buildEditRequest,
  clampQuantity,
  editBlockedReason,
  estimateSubtotal,
  hasChanges,
  newLineKey,
  toEditLines,
  type EditLine,
} from "@/features/orders/editOrder";

type Props = {
  open: boolean;
  order: OrderRecord;
  onClose: () => void;
  /** Called with the saved order; the caller reloads anything else it shows. */
  onSaved: (result: OrderEditResult) => void;
  /** The order changed under us (409): reload it before editing again. */
  onStale: () => void;
};

/** Pending options for a new dish that has modifier groups. */
type Picking = { item: MenuItemRecord; groups: MenuModifierGroupRecord[]; chosen: Record<string, string[]> };

export function EditOrderModal({ open, order, onClose, onSaved, onStale }: Props) {
  const { session, authenticatedFetch } = useStaffSession();
  const role = session?.user.role;
  const [lines, setLines] = useState<EditLine[]>(() => toEditLines(order));
  const [removePromo, setRemovePromo] = useState(false);
  const [reason, setReason] = useState("");
  const [menu, setMenu] = useState<MenuItemRecord[] | null>(null);
  const [search, setSearch] = useState("");
  const [picking, setPicking] = useState<Picking | null>(null);
  const [preview, setPreview] = useState<OrderEditResult | null>(null);
  const [previewError, setPreviewError] = useState("");
  const [previewing, setPreviewing] = useState(false);
  const [pin, setPin] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [stale, setStale] = useState(false);
  const previewSeq = useRef(0);

  // Fresh copy of the order each time the modal opens.
  useEffect(() => {
    if (!open) return;
    setLines(toEditLines(order));
    setRemovePromo(false);
    setReason("");
    setPin("");
    setError("");
    setStale(false);
    setPreview(null);
    setPreviewError("");
    setPicking(null);
  }, [open, order]);

  useEffect(() => {
    if (!open || menu) return;
    authenticatedFetch((s) => getMenuItems(s))
      .then((items) => setMenu(items.filter((item) => item.active && item.available)))
      .catch(() => setMenu([]));
  }, [authenticatedFetch, menu, open]);

  const blocked = editBlockedReason(order, role);
  const changed = hasChanges(order, lines, removePromo);
  const request = useMemo(() => buildEditRequest(order, lines, { removePromo, reason }), [order, lines, removePromo, reason]);

  // Server preview, debounced: the totals shown are always the server's.
  useEffect(() => {
    if (!open || blocked || !changed || lines.length === 0) {
      setPreview(null);
      setPreviewError("");
      return;
    }
    const seq = ++previewSeq.current;
    setPreviewing(true);
    const timer = window.setTimeout(() => {
      authenticatedFetch((s) => previewOrderEdit(s, order.id, request))
        .then((result) => {
          if (seq !== previewSeq.current) return;
          setPreview(result);
          setPreviewError("");
        })
        .catch((err) => {
          if (seq !== previewSeq.current) return;
          setPreview(null);
          if (errorStatus(err) === 409 && /changed by someone else/i.test(String(err?.message))) setStale(true);
          setPreviewError(err instanceof Error ? err.message : "Could not price the change");
        })
        .finally(() => {
          if (seq === previewSeq.current) setPreviewing(false);
        });
    }, 350);
    return () => window.clearTimeout(timer);
  }, [authenticatedFetch, blocked, changed, lines.length, open, order.id, request]);

  const needsApproval = preview ? preview.needsApproval : approvalLikely(order, lines, role);
  const imageOf = useMemo(() => new Map((menu ?? []).map((item) => [item.id, item.imageUrl])), [menu]);
  const when = (iso?: string | null) => (iso ? new Date(iso).toLocaleString([], { dateStyle: "medium", timeStyle: "short" }) : null);
  const matches = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!menu || !q) return [];
    return menu.filter((item) => item.name.toLowerCase().includes(q) || item.categoryName?.toLowerCase().includes(q)).slice(0, 8);
  }, [menu, search]);

  function update(key: string, patch: Partial<EditLine>) {
    setLines((current) => current.map((line) => (line.key === key ? { ...line, ...patch } : line)));
  }

  function remove(key: string) {
    setLines((current) => current.filter((line) => line.key !== key));
  }

  async function startAdd(item: MenuItemRecord) {
    setSearch("");
    let groups: MenuModifierGroupRecord[] = [];
    try {
      groups = await getMenuItemModifiers(item.id);
    } catch {
      groups = [];
    }
    if (groups.length === 0) {
      addLine(item, [], []);
      return;
    }
    setPicking({ item, groups, chosen: {} });
  }

  function addLine(item: MenuItemRecord, optionIds: string[], optionNames: string[], extra = 0) {
    setLines((current) => [
      ...current,
      {
        key: newLineKey(),
        menuItemId: item.id,
        name: item.name,
        unitPrice: Number.parseFloat(item.price) + extra,
        quantity: 1,
        notes: "",
        options: optionNames,
        modifierOptionIds: optionIds,
      },
    ]);
  }

  function togglePick(group: MenuModifierGroupRecord, optionId: string) {
    setPicking((current) => {
      if (!current) return current;
      const selected = current.chosen[group.id] ?? [];
      const next = group.selectionType === "SINGLE"
        ? [optionId]
        : selected.includes(optionId) ? selected.filter((id) => id !== optionId) : [...selected, optionId];
      return { ...current, chosen: { ...current.chosen, [group.id]: next } };
    });
  }

  const pickMissing = picking?.groups.find((g) => {
    const count = (picking.chosen[g.id] ?? []).length;
    return (g.required && count === 0) || (g.minSelect != null && count < g.minSelect) || (g.maxSelect != null && count > g.maxSelect);
  });

  function confirmPick() {
    if (!picking || pickMissing) return;
    const options = picking.groups.flatMap((g) => g.options.filter((o) => (picking.chosen[g.id] ?? []).includes(o.id)));
    addLine(picking.item, options.map((o) => o.id), options.map((o) => o.name),
      options.reduce((sum, o) => sum + Number.parseFloat(o.priceDelta), 0));
    setPicking(null);
  }

  async function save() {
    if (!changed || lines.length === 0 || saving) return;
    setSaving(true);
    setError("");
    try {
      let overrideToken: string | undefined;
      if (needsApproval && role === "CASHIER") {
        if (!pin.trim()) {
          setError("A manager needs to enter their PIN to approve this change.");
          return;
        }
        const approval = await authenticatedFetch((s) => verifyManagerPin(s, { pin: pin.trim(), actionType: "VOID" }));
        overrideToken = approval.overrideToken;
      }
      const result = await authenticatedFetch((s) =>
        editOrderItems(s, order.id, buildEditRequest(order, lines, { removePromo, reason, overrideToken })));
      onSaved(result);
    } catch (err) {
      if (errorStatus(err) === 409 && /changed by someone else/i.test(String((err as Error)?.message))) setStale(true);
      setError(err instanceof Error ? err.message : "Could not save the change");
    } finally {
      setSaving(false);
    }
  }

  const estimate = estimateSubtotal(lines);
  const footer = (
    <>
      <button type="button" className="btn btn-secondary" onClick={onClose} disabled={saving}>Discard</button>
      <button
        type="button"
        className="btn btn-primary disabled:opacity-60"
        onClick={() => void save()}
        disabled={Boolean(blocked) || !changed || lines.length === 0 || saving || stale || Boolean(previewError && !preview)}
      >
        {saving ? <><Spinner /> Saving…</> : needsApproval && role === "CASHIER" ? "Approve and save" : "Save changes"}
      </button>
    </>
  );

  return (
    <Modal open={open} onClose={onClose} title={`Edit order #${order.id.slice(0, 8).toUpperCase()}`} footer={footer} size="wide">
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_280px]">
        <div className="grid content-start gap-4">
          <section aria-label="Order information" className="flex flex-wrap gap-x-4 gap-y-1 text-sm text-ink-soft">
            <span>{order.type.replace("_", " ")}</span>
            <span>Status: <strong className="text-ink">{order.status}</strong></span>
            {order.tableNumber ? <span>Table {order.tableNumber}</span> : null}
            {order.pickupCode ? <span>Pickup {order.pickupCode}</span> : null}
            {order.customerName || order.guestName ? <span>{order.customerName ?? order.guestName}</span> : null}
            <span>Placed {when(order.createdAt)}</span>
            {order.channel ? <span>Via {order.channel}</span> : null}
          </section>

          {blocked ? <p className="alert alert-info">{blocked}</p> : null}
          {stale ? (
            <div className="alert alert-danger flex flex-wrap items-center justify-between gap-2">
              <span>Someone else changed this order. Reload it and make your change again.</span>
              <button type="button" className="btn btn-secondary btn-sm" onClick={onStale}>Reload order</button>
            </div>
          ) : null}

          <section aria-label="Items" className="grid gap-2">
            <h3 className="font-semibold text-ink">Items</h3>
            {lines.length === 0 ? <p className="text-sm text-danger-on">An order needs at least one item. To remove everything, cancel the order instead.</p> : null}
            <ul className="grid gap-2">
              {lines.map((line) => (
                <li key={line.key} className="rounded-xl border border-line bg-surface p-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    {imageOf.get(line.menuItemId) ? (
                      // eslint-disable-next-line @next/next/no-img-element -- menu images come from the media service at any size
                      <img src={imageOf.get(line.menuItemId)} alt="" className="h-12 w-12 shrink-0 rounded-lg object-cover" />
                    ) : null}
                    <div className="min-w-0 flex-1">
                      <p className="font-medium text-ink">
                        {line.name}
                        {!line.itemId ? <span className="ml-2 rounded bg-brand/10 px-1.5 py-0.5 text-xs text-brand">new</span> : null}
                      </p>
                      <p className="text-xs text-ink-soft">
                        {formatMoney(line.unitPrice)} each{line.options.length ? ` · ${line.options.join(", ")}` : ""}
                        {line.itemId ? " · price as sold" : " · today's price"}
                      </p>
                    </div>
                    <div className="flex items-center gap-1">
                      <button type="button" className="btn btn-secondary btn-sm" aria-label={`Fewer ${line.name}`}
                        onClick={() => update(line.key, { quantity: clampQuantity(line.quantity - 1) })} disabled={Boolean(blocked) || line.quantity <= 1}>−</button>
                      <input
                        className="input w-14 text-center"
                        type="number"
                        min={1}
                        max={999}
                        aria-label={`Quantity of ${line.name}`}
                        value={line.quantity}
                        disabled={Boolean(blocked)}
                        onChange={(e) => update(line.key, { quantity: clampQuantity(Number(e.target.value)) })}
                      />
                      <button type="button" className="btn btn-secondary btn-sm" aria-label={`More ${line.name}`}
                        onClick={() => update(line.key, { quantity: clampQuantity(line.quantity + 1) })} disabled={Boolean(blocked)}>+</button>
                      <button type="button" className="btn btn-ghost btn-sm text-danger-on" onClick={() => remove(line.key)} disabled={Boolean(blocked)}>Remove</button>
                    </div>
                  </div>
                  <input
                    className="input mt-2 w-full text-sm"
                    placeholder="Note for the kitchen"
                    aria-label={`Note for ${line.name}`}
                    maxLength={500}
                    value={line.notes}
                    disabled={Boolean(blocked)}
                    onChange={(e) => update(line.key, { notes: e.target.value })}
                  />
                </li>
              ))}
            </ul>

            {!blocked ? (
              <div className="relative">
                <input
                  className="input w-full"
                  placeholder={menu ? "Add a dish: type to search the menu" : "Loading menu…"}
                  aria-label="Search the menu to add a dish"
                  value={search}
                  disabled={!menu}
                  onChange={(e) => setSearch(e.target.value)}
                />
                {matches.length > 0 ? (
                  <ul className="mt-1 grid gap-1 rounded-xl border border-line bg-surface p-1">
                    {matches.map((item) => (
                      <li key={item.id}>
                        <button type="button" className="flex w-full justify-between rounded-lg px-3 py-2 text-left text-sm hover:bg-ivory" onClick={() => void startAdd(item)}>
                          <span>{item.name}</span>
                          <span className="text-ink-soft">{formatMoney(item.price)}</span>
                        </button>
                      </li>
                    ))}
                  </ul>
                ) : null}
              </div>
            ) : null}

            {picking ? (
              <div className="grid gap-3 rounded-xl border border-brand/40 bg-ivory p-3" aria-label={`Options for ${picking.item.name}`}>
                <p className="font-medium">Options for {picking.item.name}</p>
                {picking.groups.map((group) => (
                  <fieldset key={group.id} className="grid gap-1">
                    <legend className="text-sm font-semibold">{group.name}{group.required ? " (required)" : ""}</legend>
                    {group.options.map((option) => (
                      <label key={option.id} className="flex items-center gap-2 text-sm">
                        <input
                          type={group.selectionType === "SINGLE" ? "radio" : "checkbox"}
                          name={`pick-${group.id}`}
                          checked={(picking.chosen[group.id] ?? []).includes(option.id)}
                          onChange={() => togglePick(group, option.id)}
                        />
                        {option.name}
                        {Number.parseFloat(option.priceDelta) ? <span className="text-ink-soft">+{formatMoney(option.priceDelta)}</span> : null}
                      </label>
                    ))}
                  </fieldset>
                ))}
                {pickMissing ? <p className="text-xs text-ink-soft">Choose {pickMissing.name}.</p> : null}
                <div className="flex gap-2">
                  <button type="button" className="btn btn-primary btn-sm" onClick={confirmPick} disabled={Boolean(pickMissing)}>Add</button>
                  <button type="button" className="btn btn-secondary btn-sm" onClick={() => setPicking(null)}>Cancel</button>
                </div>
              </div>
            ) : null}
          </section>

          <section aria-label="Fulfilment" className="grid gap-1 rounded-xl border border-line p-3 text-sm">
            <h3 className="font-semibold text-ink">Fulfilment</h3>
            {order.type === "DINE_IN" ? <p>Dine-in{order.tableNumber ? ` · table ${order.tableNumber}` : ""}</p> : null}
            {order.type === "PICKUP" ? (
              <p>Pickup{order.pickupTime ? ` at ${when(order.pickupTime)}` : ""}{order.pickupCode ? ` · code ${order.pickupCode}` : ""}</p>
            ) : null}
            {order.type === "DELIVERY" ? (
              <>
                <p>Delivery{order.estimatedDeliveryTime ? ` · expected ${when(order.estimatedDeliveryTime)}` : ""}</p>
                {order.deliveryAddress ? <p className="text-ink-soft">{order.deliveryAddress}</p> : null}
              </>
            ) : null}
            {order.customerPhone || order.guestPhone ? <p className="text-ink-soft">Contact {order.customerPhone ?? order.guestPhone}</p> : null}
            {order.notes ? <p className="text-ink-soft">Order note: {order.notes}</p> : null}
            <p className="text-xs text-ink-soft">To change how the order is served, cancel it and place a new one.</p>
          </section>

          {!blocked ? (
            <section aria-label="Reason" className="grid gap-1">
              <label className="text-sm font-semibold" htmlFor="edit-reason">Reason for the change</label>
              <input id="edit-reason" className="input" maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)}
                placeholder="e.g. Guest added a drink" />
            </section>
          ) : null}
        </div>

        <aside aria-label="Summary" className="grid content-start gap-3 rounded-xl border border-line bg-ivory/60 p-4 text-sm">
          <h3 className="font-semibold text-ink">Summary</h3>
          <dl className="grid grid-cols-[1fr_auto] gap-x-3 gap-y-1">
            <dt className="text-ink-soft">Total now</dt>
            <dd className="text-right">{formatMoney(order.total)}</dd>
            <dt className="text-ink-soft">New total</dt>
            <dd className="text-right font-semibold">
              {preview ? formatMoney(preview.totalAfter) : changed ? <span className="text-ink-soft">{previewing ? "…" : "—"}</span> : formatMoney(order.total)}
            </dd>
            {preview ? (
              <>
                <dt className="text-ink-soft">Paid</dt>
                <dd className="text-right">{formatMoney(preview.paid)}</dd>
                {Number(preview.refund) > 0 ? (
                  <>
                    <dt className="text-ink-soft">To refund</dt>
                    <dd className="text-right font-semibold text-success-on">{formatMoney(preview.refund)}</dd>
                  </>
                ) : null}
                <dt className="text-ink-soft">Still to pay</dt>
                <dd className="text-right font-semibold">{formatMoney(preview.balanceDue)}</dd>
              </>
            ) : null}
          </dl>
          {preview ? (
            <p className="text-xs text-ink-soft">
              Subtotal {formatMoney(preview.order.subtotal)}
              {Number(preview.order.discountTotal ?? 0) > 0 ? ` · discounts −${formatMoney(preview.order.discountTotal)}` : ""}
              {Number(preview.order.serviceCharge ?? 0) > 0 ? ` · service ${formatMoney(preview.order.serviceCharge)}` : ""}
              {Number(preview.order.taxTotal ?? 0) > 0 ? ` · tax ${formatMoney(preview.order.taxTotal)}` : ""}
            </p>
          ) : changed ? (
            <p className="text-xs text-ink-soft">Items about {formatMoney(estimate)} before discounts, charges and tax.</p>
          ) : null}
          {previewing ? <p className="flex items-center gap-2 text-xs text-ink-soft"><Spinner /> Pricing…</p> : null}
          {previewError ? <p className="text-xs text-danger-on" role="alert">{previewError}</p> : null}

          {order.promoCode ? (
            <label className="flex items-start gap-2 text-xs">
              <input type="checkbox" checked={removePromo} onChange={(e) => setRemovePromo(e.target.checked)} disabled={Boolean(blocked)} />
              <span>Remove promo code <strong>{order.promoCode}</strong></span>
            </label>
          ) : null}

          {needsApproval && role === "CASHIER" && !blocked ? (
            <div className="grid gap-1 rounded-lg border border-line bg-surface p-2">
              <label className="text-xs font-semibold" htmlFor="edit-pin">Manager PIN</label>
              <input id="edit-pin" className="input" type="password" inputMode="numeric" autoComplete="off" maxLength={6}
                value={pin} onChange={(e) => setPin(e.target.value)} />
              <p className="text-xs text-ink-soft">
                {preview && Number(preview.refund) > 0 ? "A refund needs a manager's approval." : "Taking items off an order the kitchen has needs a manager's approval."}
              </p>
            </div>
          ) : null}

          {error ? <p className="alert alert-danger text-xs" role="alert">{error}</p> : null}
        </aside>
      </div>
    </Modal>
  );
}
