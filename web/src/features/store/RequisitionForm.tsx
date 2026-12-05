"use client";

import { useEffect, useMemo, useState } from "react";
import { Drawer } from "@/components/Drawer";
import { Icon } from "@/components/Icon";
import { useStaffSession } from "@/components/SessionProvider";
import { useStoreAccess } from "@/features/store/StoreAccessContext";
import { ClassBadge, Field, errorMessage, todayIso } from "@/features/store/ui";
import {
  createRequisition, getDepartments, getItemOptions, qty, updateRequisition,
  type Classification, type DepartmentOption, type ItemOption, type RequisitionDetail, type RequisitionInput, type Store,
} from "@/lib/storeApi";

type Line = { itemId: string; quantity: string; override: boolean; overrideReason: string; expectedReturnDate: string; notes: string };

const blankLine = (): Line => ({ itemId: "", quantity: "", override: false, overrideReason: "", expectedReturnDate: "", notes: "" });

/** Create a requisition, or edit one still in draft. */
export function RequisitionForm({ open, stores, existing, onClose, onSaved }: {
  open: boolean; stores: Store[]; existing?: RequisitionDetail | null; onClose: () => void; onSaved: (d: RequisitionDetail) => void;
}) {
  const { authenticatedFetch } = useStaffSession();
  const { access, can } = useStoreAccess();
  const activeStores = stores.filter((s) => s.active);
  const [storeId, setStoreId] = useState("");
  const [departmentId, setDepartmentId] = useState("");
  const [destination, setDestination] = useState("");
  const [requiredDate, setRequiredDate] = useState("");
  const [purpose, setPurpose] = useState("");
  const [notes, setNotes] = useState("");
  const [lines, setLines] = useState<Line[]>([blankLine()]);
  const [items, setItems] = useState<ItemOption[]>([]);
  const [departments, setDepartments] = useState<DepartmentOption[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const canOverride = can("store.classification.override");
  const departmentLocked = !!access?.departmentId && !can("store.requisition.view_all") && access.role !== "ADMIN";

  useEffect(() => {
    if (!open) return;
    setError("");
    if (existing) {
      setStoreId(existing.summary.storeId);
      setDepartmentId(existing.summary.departmentId);
      setDestination(existing.destination ?? "");
      setRequiredDate(existing.summary.requiredDate ?? "");
      setPurpose(existing.summary.purpose ?? "");
      setNotes(existing.notes ?? "");
      setLines(existing.lines.map((l) => ({
        itemId: l.itemId, quantity: String(l.requestedQty), override: l.classificationOverridden, overrideReason: l.overrideReason ?? "",
        expectedReturnDate: l.expectedReturnDate ?? "", notes: l.notes ?? "",
      })));
    } else {
      setStoreId((current) => current || activeStores[0]?.id || "");
      setDepartmentId(access?.departmentId ?? "");
      setDestination("");
      setRequiredDate("");
      setPurpose("");
      setNotes("");
      setLines([blankLine()]);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, existing]);

  const store = stores.find((s) => s.id === storeId);

  useEffect(() => {
    if (!open || !storeId) return;
    void authenticatedFetch((s) => getItemOptions(s, storeId)).then(setItems).catch(() => setItems([]));
    void authenticatedFetch((s) => getDepartments(s, store?.branchId ?? undefined)).then(setDepartments).catch(() => setDepartments([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, storeId]);

  const served = useMemo(() => {
    if (!store || store.departments.length === 0) return departments;
    const ids = new Set(store.departments.map((d) => d.id));
    return departments.filter((d) => ids.has(d.id));
  }, [store, departments]);

  const byId = useMemo(() => new Map(items.map((i) => [i.id, i])), [items]);
  const setLine = (i: number, patch: Partial<Line>) => setLines((ls) => ls.map((l, j) => (j === i ? { ...l, ...patch } : l)));
  const effective = (l: Line): Classification | null => {
    const item = byId.get(l.itemId);
    if (!item) return null;
    if (!l.override) return item.classification;
    return item.classification === "RETURNABLE" ? "NON_RETURNABLE" : "RETURNABLE";
  };

  async function save(submit: boolean) {
    setBusy(true);
    setError("");
    try {
      const body: RequisitionInput = {
        storeId, departmentId: departmentId || null, destination: destination || null, requiredDate: requiredDate || null,
        purpose: purpose || null, notes: notes || null, submit, version: existing?.version,
        lines: lines.filter((l) => l.itemId).map((l) => ({
          itemId: l.itemId, quantity: Number(l.quantity),
          classification: l.override ? effective(l) : null, overrideReason: l.override ? l.overrideReason : null,
          expectedReturnDate: effective(l) === "RETURNABLE" && l.expectedReturnDate ? l.expectedReturnDate : null, notes: l.notes || null,
        })),
      };
      const saved = existing
        ? await authenticatedFetch((s) => updateRequisition(s, existing.summary.id, body))
        : await authenticatedFetch((s) => createRequisition(s, body));
      onSaved(saved);
    } catch (err) {
      setError(errorMessage(err, "Could not save the requisition"));
    } finally {
      setBusy(false);
    }
  }

  const valid = storeId && purpose.trim() && lines.some((l) => l.itemId && Number(l.quantity) > 0);

  return (
    <Drawer open={open} title={existing ? `Edit ${existing.summary.number}` : "New requisition"} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-md" onClick={() => void save(false)} disabled={busy || !valid}>Save draft</button>
          <button type="button" className="btn btn-primary btn-md" onClick={() => void save(true)} disabled={busy || !valid}>{busy ? "Saving…" : "Submit for approval"}</button>
        </>
      )}>
      <div className="grid gap-4">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        {activeStores.length === 0 ? <p className="alert alert-warning">No store is open to you yet. Ask an administrator to set one up.</p> : null}
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="Request from store">
            <select className="select" value={storeId} onChange={(e) => setStoreId(e.target.value)} disabled={!!existing}>
              {activeStores.map((s) => <option key={s.id} value={s.id}>{s.name}{s.branchName ? ` · ${s.branchName}` : ""}</option>)}
            </select>
          </Field>
          <Field label="Requesting department" hint={departmentLocked ? "From your employee record" : undefined}>
            <select className="select" value={departmentId} onChange={(e) => setDepartmentId(e.target.value)} disabled={departmentLocked}>
              {departmentLocked ? <option value={access?.departmentId ?? ""}>{access?.departmentName}</option> : <option value="">Choose department</option>}
              {!departmentLocked ? served.map((d) => <option key={d.id} value={d.id}>{d.name}</option>) : null}
            </select>
          </Field>
          <Field label="Needed by"><input className="input" type="date" min={todayIso()} value={requiredDate} onChange={(e) => setRequiredDate(e.target.value)} /></Field>
          <Field label="Destination / location" hint="Optional"><input className="input" value={destination} onChange={(e) => setDestination(e.target.value)} maxLength={160} /></Field>
        </div>
        <Field label="Purpose"><input className="input" value={purpose} onChange={(e) => setPurpose(e.target.value)} maxLength={500} placeholder="e.g. Saturday banquet service" /></Field>

        <section className="grid gap-3">
          <h3 className="heading-sm">Items</h3>
          {lines.map((l, i) => {
            const item = byId.get(l.itemId);
            const cls = effective(l);
            return (
              <div key={i} className="grid gap-2 rounded-lg border border-line p-3">
                <div className="grid grid-cols-[1fr_7rem_auto] items-end gap-2">
                  <Field label={`Item ${i + 1}`}>
                    <select className="select" value={l.itemId} onChange={(e) => setLine(i, { itemId: e.target.value, override: false, overrideReason: "" })}>
                      <option value="">Choose item</option>
                      {items.filter((x) => x.id === l.itemId || !lines.some((o) => o.itemId === x.id)).map((x) => (
                        <option key={x.id} value={x.id}>{x.name} ({x.sku}){x.available !== null ? ` · ${qty(x.available)} ${x.unitCode} in store` : ""}</option>
                      ))}
                    </select>
                  </Field>
                  <Field label={item ? `Qty (${item.unitCode})` : "Qty"}>
                    <input className="input" type="number" min="0" step={item?.decimalUnit ? "any" : "1"} value={l.quantity} onChange={(e) => setLine(i, { quantity: e.target.value })} />
                  </Field>
                  <button type="button" className="btn btn-ghost btn-sm mb-1" aria-label="Remove line" onClick={() => setLines((ls) => (ls.length === 1 ? [blankLine()] : ls.filter((_, j) => j !== i)))}>
                    <Icon name="trash" size={16} />
                  </button>
                </div>
                {item ? (
                  <div className="flex flex-wrap items-center gap-3 text-sm">
                    {cls ? <ClassBadge value={cls} overridden={l.override} /> : null}
                    {canOverride ? (
                      <label className="flex items-center gap-2 text-ink-soft">
                        <input type="checkbox" checked={l.override} onChange={(e) => setLine(i, { override: e.target.checked })} />
                        Change to {item.classification === "RETURNABLE" ? "non-returnable" : "returnable"} for this request
                      </label>
                    ) : null}
                  </div>
                ) : null}
                {l.override ? (
                  <Field label="Reason for changing the classification"><input className="input" value={l.overrideReason} onChange={(e) => setLine(i, { overrideReason: e.target.value })} maxLength={500} /></Field>
                ) : null}
                {cls === "RETURNABLE" ? (
                  <Field label="Expected return date" hint={`Blank uses ${item?.defaultReturnDays ?? "the store's default"} days from issue`}>
                    <input className="input" type="date" min={todayIso()} value={l.expectedReturnDate} onChange={(e) => setLine(i, { expectedReturnDate: e.target.value })} />
                  </Field>
                ) : null}
              </div>
            );
          })}
          <button type="button" className="btn btn-secondary btn-sm justify-self-start" onClick={() => setLines((ls) => [...ls, blankLine()])}>
            <Icon name="plus" size={14} /> Add item
          </button>
        </section>
        <Field label="Notes"><textarea className="input" rows={2} value={notes} onChange={(e) => setNotes(e.target.value)} maxLength={2000} /></Field>
      </div>
    </Drawer>
  );
}
