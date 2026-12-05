"use client";

import { useSearchParams } from "next/navigation";
import { Suspense, useCallback, useEffect, useState } from "react";
import { Drawer } from "@/components/Drawer";
import { Icon } from "@/components/Icon";
import { Modal } from "@/components/Modal";
import { EmptyState, ErrorState, PageHeader } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { useStoreAccess } from "@/features/store/StoreAccessContext";
import {
  Detail, Field, Pager, SearchBox, StoreGuard, StoreTabs, TableSkeleton, errorMessage, formatDateTime, useDebounced,
} from "@/features/store/ui";
import { formatMoney } from "@/lib/brand";
import {
  getItem, getItemOptions, getReceipts, getStores, newRequestKey, qty, receiveGoods,
  type GoodsReceipt, type ItemOption, type Page, type ReceiptFilters, type Store,
} from "@/lib/storeApi";

export default function ReceivingPage() {
  return (
    <StoreGuard anyOf={["store.stock.receive", "store.audit.view"]} title="Goods received access required">
      <Suspense fallback={<TableSkeleton />}>
        <Receiving />
      </Suspense>
    </StoreGuard>
  );
}

function Receiving() {
  const params = useSearchParams();
  const { authenticatedFetch } = useStaffSession();
  const { can } = useStoreAccess();
  const [search, setSearch] = useState("");
  const q = useDebounced(search);
  const [filters, setFilters] = useState<ReceiptFilters>({ page: 0, size: 25 });
  const [data, setData] = useState<Page<GoodsReceipt> | null>(null);
  const [stores, setStores] = useState<Store[]>([]);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [receiving, setReceiving] = useState(params.get("new") === "1");
  const [viewing, setViewing] = useState<GoodsReceipt | null>(null);

  useEffect(() => {
    void authenticatedFetch((s) => getStores(s, { includeInactive: true })).then(setStores).catch(() => setStores([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      setData(await authenticatedFetch((s) => getReceipts(s, { ...filters, q })));
    } catch (err) {
      setError(errorMessage(err, "Could not load goods received notes"));
    } finally {
      setLoading(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [filters, q]);

  useEffect(() => { void load(); }, [load]);
  const set = (patch: Partial<ReceiptFilters>) => setFilters((f) => ({ ...f, ...patch, page: patch.page ?? 0 }));
  const canReceive = can("store.stock.receive");

  return (
    <div className="grid gap-6">
      <PageHeader eyebrow="Store & Inventory" title="Goods received" icon="download"
        description="Deliveries from suppliers. Each one adds to the store's stock and updates the item's cost to the weighted average of what is held."
        actions={canReceive ? (
          <button type="button" className="btn btn-primary btn-md" onClick={() => setReceiving(true)}>
            <Icon name="plus" size={16} /> Receive delivery
          </button>
        ) : undefined} />
      <StoreTabs />
      <section className="panel grid gap-4">
        <div className="grid gap-3 md:grid-cols-[minmax(0,2fr)_repeat(3,minmax(0,1fr))]">
          <SearchBox value={search} onChange={setSearch} placeholder="GRN number, supplier or invoice" />
          <select className="select" aria-label="Store" value={filters.storeId ?? ""} onChange={(e) => set({ storeId: e.target.value || undefined })}>
            <option value="">All stores</option>
            {stores.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
          </select>
          <input className="input" type="date" aria-label="From" value={filters.from ?? ""} onChange={(e) => set({ from: e.target.value || undefined })} />
          <input className="input" type="date" aria-label="To" value={filters.to ?? ""} onChange={(e) => set({ to: e.target.value || undefined })} />
        </div>
        {error ? <ErrorState message={error} onRetry={load} /> : !data && loading ? <TableSkeleton /> : data && data.items.length === 0 ? (
          <EmptyState icon="download" title="No deliveries recorded" description={canReceive ? "Record a delivery when goods arrive from a supplier." : undefined} />
        ) : data ? (
          <>
            <div className={`overflow-x-auto ${loading ? "opacity-60" : ""}`}>
              <table className="data-table">
                <thead><tr><th>GRN</th><th>Received</th><th>Store</th><th>Supplier</th><th className="text-right">Lines</th><th className="text-right">Value</th></tr></thead>
                <tbody>
                  {data.items.map((r) => (
                    <tr key={r.id}>
                      <td><button type="button" className="tabular font-semibold hover:text-brand" onClick={() => setViewing(r)}>{r.number}</button></td>
                      <td>{formatDateTime(r.receivedAt)}<p className="text-xs text-ink-muted">by {r.receivedByName ?? "—"}</p></td>
                      <td>{r.storeName}{r.branchName ? <p className="text-xs text-ink-muted">{r.branchName}</p> : null}</td>
                      <td>{r.supplier}{r.supplierReference ? <p className="text-xs text-ink-muted">Ref {r.supplierReference}</p> : null}</td>
                      <td className="text-right tabular">{r.lines.length}</td>
                      <td className="text-right tabular font-semibold">{formatMoney(r.totalValue)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <Pager page={data.page} size={data.size} total={data.total} onPage={(page) => set({ page })} />
          </>
        ) : null}
      </section>
      <ReceiveDrawer open={receiving} stores={stores.filter((s) => s.active && s.canOperate)} onClose={() => setReceiving(false)}
        onDone={(r) => { setReceiving(false); setViewing(r); void load(); }} />
      {viewing ? <ReceiptModal receipt={viewing} onClose={() => setViewing(null)} /> : null}
    </div>
  );
}

type Line = {
  key: string; itemId: string; label: string; units: { id: string; code: string; factor: number }[]; unitId: string;
  quantity: string; unitCost: string; suppliesKitchen: boolean;
};

function ReceiveDrawer({ open, stores, onClose, onDone }: { open: boolean; stores: Store[]; onClose: () => void; onDone: (r: GoodsReceipt) => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [storeId, setStoreId] = useState("");
  const [supplier, setSupplier] = useState("");
  const [reference, setReference] = useState("");
  const [notes, setNotes] = useState("");
  const [lines, setLines] = useState<Line[]>([]);
  const [options, setOptions] = useState<ItemOption[]>([]);
  const [requestKey, setRequestKey] = useState(newRequestKey());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!open) return;
    setStoreId((cur) => cur || stores[0]?.id || "");
    setSupplier("");
    setReference("");
    setNotes("");
    setLines([]);
    setError("");
    setRequestKey(newRequestKey());
  }, [open, stores]);

  useEffect(() => {
    if (!open || !storeId) return;
    void authenticatedFetch((s) => getItemOptions(s, storeId)).then(setOptions).catch(() => setOptions([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, storeId]);

  async function addItem(itemId: string) {
    if (!itemId || lines.some((l) => l.itemId === itemId)) return;
    try {
      const { item } = await authenticatedFetch((s) => getItem(s, itemId));
      const units = [{ id: item.baseUnit.id, code: item.baseUnit.code, factor: 1 },
        ...item.conversions.filter((c) => c.unitId !== item.baseUnit.id).map((c) => ({ id: c.unitId, code: c.code, factor: c.factor }))];
      const unitId = item.purchaseUnit?.id && units.some((u) => u.id === item.purchaseUnit?.id) ? item.purchaseUnit.id : item.baseUnit.id;
      const factor = units.find((u) => u.id === unitId)?.factor ?? 1;
      setLines((ls) => [...ls, {
        key: item.id, itemId: item.id, label: `${item.sku} · ${item.name}`, units, unitId, quantity: "",
        unitCost: item.costPrice === null ? "" : String(Number((item.costPrice * factor).toFixed(2))), suppliesKitchen: !!item.ingredientId,
      }]);
    } catch (err) {
      setError(errorMessage(err, "Could not load the item"));
    }
  }

  const update = (i: number, patch: Partial<Line>) => setLines((ls) => ls.map((l, j) => (j === i ? { ...l, ...patch } : l)));
  const total = lines.reduce((sum, l) => sum + (Number(l.quantity) || 0) * (Number(l.unitCost) || 0), 0);
  const invalid = !storeId || !supplier.trim() || lines.length === 0
    || lines.some((l) => !(Number(l.quantity) > 0) || l.unitCost.trim() === "" || Number(l.unitCost) < 0);

  async function save() {
    setBusy(true);
    setError("");
    try {
      onDone(await authenticatedFetch((s) => receiveGoods(s, {
        requestKey, storeId, supplier: supplier.trim(), supplierReference: reference.trim() || null, notes: notes.trim() || null,
        lines: lines.map((l) => ({ itemId: l.itemId, unitId: l.unitId, quantity: Number(l.quantity), unitCost: Number(l.unitCost) })),
      })));
    } catch (err) {
      setError(errorMessage(err, "Could not record the delivery"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Drawer open={open} title="Receive delivery" onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-md" onClick={onClose} disabled={busy}>Cancel</button>
          <button type="button" className="btn btn-primary btn-md" onClick={() => void save()} disabled={busy || invalid}>
            {busy ? "Saving…" : `Receive ${formatMoney(total)}`}
          </button>
        </>
      )}>
      <div className="grid gap-4">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        {stores.length === 0 ? <p className="alert alert-warning">You are not assigned to an open store you can receive into.</p> : null}
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="Into store">
            <select className="select" value={storeId} onChange={(e) => { setStoreId(e.target.value); setLines([]); }}>
              {stores.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
            </select>
          </Field>
          <Field label="Supplier"><input className="input" value={supplier} onChange={(e) => setSupplier(e.target.value)} maxLength={160} /></Field>
          <Field label="Supplier invoice / delivery note" hint="Optional"><input className="input" value={reference} onChange={(e) => setReference(e.target.value)} maxLength={80} /></Field>
        </div>
        <Field label="Add item">
          <select className="select" value="" onChange={(e) => void addItem(e.target.value)} disabled={!storeId}>
            <option value="">Choose an item…</option>
            {options.filter((o) => !lines.some((l) => l.itemId === o.id)).map((o) => <option key={o.id} value={o.id}>{o.sku} · {o.name}</option>)}
          </select>
        </Field>
        {lines.length === 0 ? <p className="text-sm text-ink-muted">Add the items on the delivery note.</p> : (
          <ul className="grid gap-3">
            {lines.map((l, i) => {
              const unit = l.units.find((u) => u.id === l.unitId);
              const base = (Number(l.quantity) || 0) * (unit?.factor ?? 1);
              return (
                <li key={l.key} className="grid gap-2 rounded-lg border border-line p-3">
                  <div className="flex items-start justify-between gap-2">
                    <p className="text-sm font-semibold">{l.label}{l.suppliesKitchen ? <span className="badge badge-info ml-2">Kitchen ingredient</span> : null}</p>
                    <button type="button" className="btn btn-ghost btn-sm" aria-label={`Remove ${l.label}`} onClick={() => setLines((ls) => ls.filter((_, j) => j !== i))}>
                      <Icon name="trash" size={16} />
                    </button>
                  </div>
                  <div className="grid grid-cols-3 gap-2">
                    <Field label="Unit">
                      <select className="select" value={l.unitId} onChange={(e) => update(i, { unitId: e.target.value })}>
                        {l.units.map((u) => <option key={u.id} value={u.id}>{u.code}</option>)}
                      </select>
                    </Field>
                    <Field label="Quantity"><input className="input" type="number" min="0" step="any" value={l.quantity} onChange={(e) => update(i, { quantity: e.target.value })} /></Field>
                    <Field label={`Price per ${unit?.code ?? "unit"} (GHS)`}><input className="input" type="number" min="0" step="0.01" value={l.unitCost} onChange={(e) => update(i, { unitCost: e.target.value })} /></Field>
                  </div>
                  <p className="text-xs text-ink-muted">
                    {unit && unit.factor !== 1 && base > 0 ? `${qty(base)} ${l.units[0].code} into stock · ` : ""}
                    Line value {formatMoney((Number(l.quantity) || 0) * (Number(l.unitCost) || 0))}
                  </p>
                </li>
              );
            })}
          </ul>
        )}
        <Field label="Notes"><textarea className="input" rows={2} value={notes} onChange={(e) => setNotes(e.target.value)} maxLength={1000} /></Field>
      </div>
    </Drawer>
  );
}

function ReceiptModal({ receipt, onClose }: { receipt: GoodsReceipt; onClose: () => void }) {
  return (
    <Modal open title={`Goods received ${receipt.number}`} onClose={onClose}
      footer={<button type="button" className="btn btn-secondary btn-sm" onClick={onClose}>Close</button>}>
      <div className="grid gap-3">
        <dl className="grid gap-2 sm:grid-cols-2">
          <Detail label="Store" value={receipt.storeName} />
          <Detail label="Received" value={`${formatDateTime(receipt.receivedAt)} by ${receipt.receivedByName ?? "—"}`} />
          <Detail label="Supplier" value={receipt.supplier} />
          <Detail label="Invoice / delivery note" value={receipt.supplierReference} />
        </dl>
        <table className="data-table text-sm">
          <thead><tr><th>Item</th><th className="text-right">Received</th><th className="text-right">Price</th><th className="text-right">Value</th></tr></thead>
          <tbody>
            {receipt.lines.map((l) => (
              <tr key={l.lineNo}>
                <td>{l.itemName}<p className="text-xs text-ink-muted">{l.sku}{l.suppliesKitchen ? " · kitchen ingredient" : ""}</p></td>
                <td className="text-right tabular">{qty(l.quantity)} {l.unitCode}{l.unitCode !== l.baseUnitCode ? <p className="text-xs text-ink-muted">{qty(l.quantityBase)} {l.baseUnitCode}</p> : null}</td>
                <td className="text-right tabular">{formatMoney(l.unitCost)}</td>
                <td className="text-right tabular">{formatMoney(l.lineValue)}</td>
              </tr>
            ))}
          </tbody>
          <tfoot><tr><td colSpan={3} className="text-right font-semibold">Total</td><td className="text-right tabular font-semibold">{formatMoney(receipt.totalValue)}</td></tr></tfoot>
        </table>
        {receipt.notes ? <p className="text-sm text-ink-soft">{receipt.notes}</p> : null}
      </div>
    </Modal>
  );
}
