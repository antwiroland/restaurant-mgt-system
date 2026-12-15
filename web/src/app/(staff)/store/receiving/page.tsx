"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { Suspense, useCallback, useEffect, useState } from "react";
import { Drawer } from "@/components/Drawer";
import { Icon } from "@/components/Icon";
import { Modal } from "@/components/Modal";
import { EmptyState, ErrorState, PageHeader } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { useStoreAccess } from "@/features/store/StoreAccessContext";
import {
  Detail, Field, Pager, SearchBox, StoreBadge, StoreGuard, StoreTabs, TableSkeleton, errorMessage, formatDate, formatDateTime,
  todayIso, useDebounced,
} from "@/features/store/ui";
import { saveDownloadedFile } from "@/lib/apiClient";
import { formatMoney } from "@/lib/brand";
import {
  attachReceiptDocument, cancelReceipt, confirmReceipt, downloadReceiptDocument, downloadReceiptPdf, getItem, getItemOptions, getReceipt,
  getReceipts, getStores, getSuppliers, newRequestKey, qty, receiveGoods, updateReceipt,
  type GoodsReceipt, type ItemOption, type Page, type ReceiptDocumentKind, type ReceiptFilters, type ReceiptInput, type Store,
  type Supplier,
} from "@/lib/storeApi";

export default function ReceivingPage() {
  return (
    <StoreGuard anyOf={["store.stock.receive", "store.receipt.create", "store.audit.view"]} title="Goods received access required">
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
  const [filters, setFilters] = useState<ReceiptFilters>({ page: 0, size: 25, supplierId: params.get("supplierId") ?? undefined });
  const [data, setData] = useState<Page<GoodsReceipt> | null>(null);
  const [stores, setStores] = useState<Store[]>([]);
  const [suppliers, setSuppliers] = useState<Supplier[]>([]);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [receiving, setReceiving] = useState(params.get("new") === "1");
  const [editing, setEditing] = useState<GoodsReceipt | null>(null);
  const [viewing, setViewing] = useState<GoodsReceipt | null>(null);

  const loadSuppliers = useCallback(() => {
    void authenticatedFetch((s) => getSuppliers(s, { size: 500 })).then((p) => setSuppliers(p.items)).catch(() => setSuppliers([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    void authenticatedFetch((s) => getStores(s, { includeInactive: true })).then(setStores).catch(() => setStores([]));
    loadSuppliers();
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
  const canRecord = can("store.stock.receive", "store.receipt.create");

  return (
    <div className="grid gap-6">
      <PageHeader eyebrow="Store & Inventory" title="Goods received" icon="download"
        description="Deliveries from suppliers. A delivery adds to stock only once it is confirmed, and only the quantity accepted: damaged and rejected goods are recorded but not stocked."
        actions={canRecord ? (
          <button type="button" className="btn btn-primary btn-md" onClick={() => { setEditing(null); setReceiving(true); }}>
            <Icon name="plus" size={16} /> Record delivery
          </button>
        ) : undefined} />
      <StoreTabs />
      <section className="panel grid gap-4">
        <div className="grid gap-3 md:grid-cols-[minmax(0,2fr)_repeat(5,minmax(0,1fr))]">
          <SearchBox value={search} onChange={setSearch} placeholder="GRN, supplier, invoice or delivery note" />
          <select className="select" aria-label="Status" value={filters.status ?? ""} onChange={(e) => set({ status: (e.target.value || undefined) as ReceiptFilters["status"] })}>
            <option value="">Any status</option>
            <option value="DRAFT">Awaiting confirmation</option>
            <option value="CONFIRMED">Confirmed</option>
            <option value="CANCELLED">Cancelled</option>
          </select>
          <select className="select" aria-label="Supplier" value={filters.supplierId ?? ""} onChange={(e) => set({ supplierId: e.target.value || undefined })}>
            <option value="">All suppliers</option>
            {suppliers.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
          </select>
          <select className="select" aria-label="Store" value={filters.storeId ?? ""} onChange={(e) => set({ storeId: e.target.value || undefined })}>
            <option value="">All stores</option>
            {stores.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
          </select>
          <input className="input" type="date" aria-label="From" value={filters.from ?? ""} onChange={(e) => set({ from: e.target.value || undefined })} />
          <input className="input" type="date" aria-label="To" value={filters.to ?? ""} onChange={(e) => set({ to: e.target.value || undefined })} />
        </div>
        {error ? <ErrorState message={error} onRetry={load} /> : !data && loading ? <TableSkeleton /> : data && data.items.length === 0 ? (
          <EmptyState icon="download" title="No deliveries recorded" description={canRecord ? "Record a delivery when goods arrive from a supplier." : undefined} />
        ) : data ? (
          <>
            <div className={`overflow-x-auto ${loading ? "opacity-60" : ""}`}>
              <table className="data-table">
                <thead><tr><th>GRN</th><th>Status</th><th>Received</th><th>Store</th><th>Supplier</th><th className="text-right">Lines</th><th className="text-right">Value</th></tr></thead>
                <tbody>
                  {data.items.map((r) => (
                    <tr key={r.id} data-record-id={r.id}>
                      <td><button type="button" className="tabular font-semibold hover:text-brand" onClick={() => setViewing(r)}>{r.number}</button></td>
                      <td>
                        <StoreBadge status={r.status} />
                        {r.discrepancies ? <p className="text-xs text-warning-on">Discrepancies</p> : null}
                      </td>
                      <td>{r.receivedOn ? formatDate(r.receivedOn) : formatDateTime(r.receivedAt)}<p className="text-xs text-ink-muted">by {r.receivedByName ?? "—"}</p></td>
                      <td>{r.storeName}{r.branchName ? <p className="text-xs text-ink-muted">{r.branchName}</p> : null}</td>
                      <td>{r.supplier}{r.invoiceNo ? <p className="text-xs text-ink-muted">Invoice {r.invoiceNo}</p> : null}</td>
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
      <ReceiveDrawer open={receiving} editing={editing} stores={stores.filter((s) => s.active && s.canOperate)}
        suppliers={suppliers.filter((s) => s.active)} canRegister={can("store.supplier.manage")} canConfirm={can("store.stock.receive")}
        onClose={() => setReceiving(false)}
        onDone={(r) => { setReceiving(false); setViewing(r); loadSuppliers(); void load(); }} />
      {viewing ? (
        <ReceiptModal receipt={viewing} onClose={() => setViewing(null)}
          onChanged={(r) => { setViewing(r); void load(); }}
          onEdit={(r) => { setViewing(null); setEditing(r); setReceiving(true); }} />
      ) : null}
    </div>
  );
}

type Line = {
  key: string; itemId: string; label: string; units: { id: string; code: string; factor: number }[]; unitId: string;
  ordered: string; received: string; damaged: string; rejected: string; unitCost: string; batchNo: string; expiryDate: string;
  remarks: string; suppliesKitchen: boolean; batchTracked: boolean; expiryTracked: boolean;
};

const num = (v: string) => (v.trim() === "" ? 0 : Number(v));
const accepted = (l: Line) => num(l.received) - num(l.damaged) - num(l.rejected);

function ReceiveDrawer({ open, editing, stores, suppliers, canRegister, canConfirm, onClose, onDone }: {
  open: boolean; editing: GoodsReceipt | null; stores: Store[]; suppliers: Supplier[]; canRegister: boolean; canConfirm: boolean;
  onClose: () => void; onDone: (r: GoodsReceipt) => void;
}) {
  const { authenticatedFetch } = useStaffSession();
  const [storeId, setStoreId] = useState("");
  const [supplierId, setSupplierId] = useState("");
  const [newSupplier, setNewSupplier] = useState("");
  const [invoiceNo, setInvoiceNo] = useState("");
  const [deliveryNoteNo, setDeliveryNoteNo] = useState("");
  const [receivedOn, setReceivedOn] = useState(todayIso());
  const [notes, setNotes] = useState("");
  const [lines, setLines] = useState<Line[]>([]);
  const [options, setOptions] = useState<ItemOption[]>([]);
  const [requestKey, setRequestKey] = useState(newRequestKey());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const lineFor = useCallback(async (itemId: string): Promise<Line> => {
    const { item } = await authenticatedFetch((s) => getItem(s, itemId));
    const units = [{ id: item.baseUnit.id, code: item.baseUnit.code, factor: 1 },
      ...item.conversions.filter((c) => c.unitId !== item.baseUnit.id).map((c) => ({ id: c.unitId, code: c.code, factor: c.factor }))];
    const unitId = item.purchaseUnit?.id && units.some((u) => u.id === item.purchaseUnit?.id) ? item.purchaseUnit.id : item.baseUnit.id;
    const factor = units.find((u) => u.id === unitId)?.factor ?? 1;
    return {
      key: item.id, itemId: item.id, label: `${item.sku} · ${item.name}`, units, unitId, ordered: "", received: "", damaged: "", rejected: "",
      unitCost: item.costPrice === null ? "" : String(Number((item.costPrice * factor).toFixed(2))), batchNo: "", expiryDate: "", remarks: "",
      suppliesKitchen: !!item.ingredientId, batchTracked: item.batchTracked, expiryTracked: item.expiryTracked,
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (!open) return;
    setError("");
    setRequestKey(newRequestKey());
    if (editing) {
      setStoreId(editing.storeId);
      setSupplierId(editing.supplierId ?? "");
      setNewSupplier("");
      setInvoiceNo(editing.invoiceNo ?? "");
      setDeliveryNoteNo(editing.deliveryNoteNo ?? "");
      setReceivedOn(editing.receivedOn ?? todayIso());
      setNotes(editing.notes ?? "");
      setLines([]);
      void Promise.all(editing.lines.map(async (l) => {
        const base = await lineFor(l.itemId);
        return {
          ...base, unitId: l.unitId ?? base.unitId, ordered: l.quantityOrdered === null ? "" : String(l.quantityOrdered),
          received: String(l.quantityReceived), damaged: l.quantityDamaged ? String(l.quantityDamaged) : "",
          rejected: l.quantityRejected ? String(l.quantityRejected) : "", unitCost: String(l.unitCost), batchNo: l.batchNo ?? "",
          expiryDate: l.expiryDate ?? "", remarks: l.remarks ?? "",
        };
      })).then(setLines).catch((err) => setError(errorMessage(err, "Could not load the delivery")));
    } else {
      setStoreId((cur) => cur || stores[0]?.id || "");
      setSupplierId("");
      setNewSupplier("");
      setInvoiceNo("");
      setDeliveryNoteNo("");
      setReceivedOn(todayIso());
      setNotes("");
      setLines([]);
    }
  }, [open, editing, stores, lineFor]);

  useEffect(() => {
    if (!open || !storeId) return;
    void authenticatedFetch((s) => getItemOptions(s, storeId)).then(setOptions).catch(() => setOptions([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, storeId]);

  async function addItem(itemId: string) {
    if (!itemId || lines.some((l) => l.itemId === itemId)) return;
    try {
      const line = await lineFor(itemId);
      setLines((ls) => [...ls, line]);
    } catch (err) {
      setError(errorMessage(err, "Could not load the item"));
    }
  }

  const update = (i: number, patch: Partial<Line>) => setLines((ls) => ls.map((l, j) => (j === i ? { ...l, ...patch } : l)));
  const total = lines.reduce((sum, l) => sum + Math.max(accepted(l), 0) * (Number(l.unitCost) || 0), 0);
  const registering = supplierId === "__new";
  const supplierChosen = registering ? newSupplier.trim() !== "" : supplierId !== "";
  const lineProblem = (l: Line) => (l.batchTracked && !l.batchNo.trim()) || (l.expiryTracked && !l.expiryDate) || !(num(l.received) > 0) || accepted(l) < 0 || l.unitCost.trim() === "" || Number(l.unitCost) < 0
    || [l.ordered, l.damaged, l.rejected].some((v) => v.trim() !== "" && Number(v) < 0);
  const invalid = !storeId || !supplierChosen || lines.length === 0 || lines.some(lineProblem);

  async function save(draft: boolean) {
    setBusy(true);
    setError("");
    const body: ReceiptInput = {
      requestKey, storeId, supplierId: registering ? null : supplierId, supplier: registering ? newSupplier.trim() : null,
      invoiceNo: invoiceNo.trim() || null, deliveryNoteNo: deliveryNoteNo.trim() || null, receivedOn: receivedOn || null,
      notes: notes.trim() || null, draft, version: editing?.version,
      lines: lines.map((l) => ({
        itemId: l.itemId, unitId: l.unitId, quantityOrdered: l.ordered.trim() === "" ? null : Number(l.ordered),
        quantityReceived: num(l.received), quantityDamaged: num(l.damaged), quantityRejected: num(l.rejected), unitCost: Number(l.unitCost),
        batchNo: l.batchNo.trim() || null, expiryDate: l.expiryDate || null, remarks: l.remarks.trim() || null,
      })),
    };
    try {
      let result: GoodsReceipt;
      if (editing) {
        result = await authenticatedFetch((s) => updateReceipt(s, editing.id, body));
        if (!draft) result = await authenticatedFetch((s) => confirmReceipt(s, result.id, result.version));
      } else {
        result = await authenticatedFetch((s) => receiveGoods(s, body));
      }
      onDone(result);
    } catch (err) {
      setError(errorMessage(err, "Could not record the delivery"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Drawer open={open} title={editing ? `Delivery ${editing.number}` : "Record delivery"} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-md" onClick={onClose} disabled={busy}>Close</button>
          <button type="button" className="btn btn-secondary btn-md" onClick={() => void save(true)} disabled={busy || invalid}>
            Save for confirmation
          </button>
          {canConfirm ? (
            <button type="button" className="btn btn-primary btn-md" onClick={() => void save(false)} disabled={busy || invalid}>
              {busy ? "Saving…" : `Confirm and stock ${formatMoney(total)}`}
            </button>
          ) : null}
        </>
      )}>
      <div className="grid gap-4">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        {stores.length === 0 ? <p className="alert alert-warning">You are not assigned to an open store you can receive into.</p> : null}
        {!canConfirm ? <p className="alert alert-info">You can record deliveries; a store officer who confirms receipts adds them to stock.</p> : null}
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="Into store">
            <select className="select" value={storeId} disabled={!!editing} onChange={(e) => { setStoreId(e.target.value); setLines([]); }}>
              {stores.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
            </select>
          </Field>
          <Field label="Supplier" hint={suppliers.length === 0 && !canRegister ? "Ask a store manager to register suppliers" : undefined}>
            <select className="select" value={supplierId} onChange={(e) => setSupplierId(e.target.value)}>
              <option value="">Choose a supplier…</option>
              {suppliers.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
              {canRegister ? <option value="__new">+ Register a new supplier</option> : null}
            </select>
          </Field>
          {registering ? (
            <Field label="New supplier name" hint="Add contact details later under Suppliers">
              <input className="input" value={newSupplier} onChange={(e) => setNewSupplier(e.target.value)} maxLength={160} />
            </Field>
          ) : null}
          <Field label="Invoice number" hint="The same invoice cannot be received twice">
            <input className="input" value={invoiceNo} onChange={(e) => setInvoiceNo(e.target.value)} maxLength={80} />
          </Field>
          <Field label="Delivery note number"><input className="input" value={deliveryNoteNo} onChange={(e) => setDeliveryNoteNo(e.target.value)} maxLength={80} /></Field>
          <Field label="Date received"><input className="input" type="date" max={todayIso()} value={receivedOn} onChange={(e) => setReceivedOn(e.target.value)} /></Field>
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
              const ok = accepted(l);
              const short = l.ordered.trim() !== "" && num(l.received) < num(l.ordered);
              return (
                <li key={l.key} className="grid gap-2 rounded-lg border border-line p-3">
                  <div className="flex items-start justify-between gap-2">
                    <p className="text-sm font-semibold">{l.label}{l.suppliesKitchen ? <span className="badge badge-info ml-2">Kitchen ingredient</span> : null}</p>
                    <button type="button" className="btn btn-ghost btn-sm" aria-label={`Remove ${l.label}`} onClick={() => setLines((ls) => ls.filter((_, j) => j !== i))}>
                      <Icon name="trash" size={16} />
                    </button>
                  </div>
                  <div className="grid grid-cols-2 gap-2 sm:grid-cols-3">
                    <Field label="Unit">
                      <select className="select" value={l.unitId} onChange={(e) => update(i, { unitId: e.target.value })}>
                        {l.units.map((u) => <option key={u.id} value={u.id}>{u.code}</option>)}
                      </select>
                    </Field>
                    <Field label="Ordered" hint="Optional"><input className="input" type="number" min="0" step="any" value={l.ordered} onChange={(e) => update(i, { ordered: e.target.value })} /></Field>
                    <Field label="Physically received"><input className="input" type="number" min="0" step="any" value={l.received} onChange={(e) => update(i, { received: e.target.value })} /></Field>
                    <Field label="Damaged"><input className="input" type="number" min="0" step="any" value={l.damaged} onChange={(e) => update(i, { damaged: e.target.value })} /></Field>
                    <Field label="Rejected"><input className="input" type="number" min="0" step="any" value={l.rejected} onChange={(e) => update(i, { rejected: e.target.value })} /></Field>
                    <Field label={`Price per ${unit?.code ?? "unit"} (GHS)`}><input className="input" type="number" min="0" step="0.01" value={l.unitCost} onChange={(e) => update(i, { unitCost: e.target.value })} /></Field>
                    <Field label="Batch" hint={l.batchTracked ? "Required" : "Optional"}><input className="input" value={l.batchNo} onChange={(e) => update(i, { batchNo: e.target.value })} maxLength={60} /></Field>
                    <Field label="Expiry" hint={l.expiryTracked ? "Required" : "Optional"}><input className="input" type="date" value={l.expiryDate} onChange={(e) => update(i, { expiryDate: e.target.value })} /></Field>
                    <Field label="Remarks"><input className="input" value={l.remarks} onChange={(e) => update(i, { remarks: e.target.value })} maxLength={500} /></Field>
                  </div>
                  <p className={`text-xs ${ok < 0 ? "text-danger" : "text-ink-muted"}`}>
                    {ok < 0 ? "Damaged and rejected cannot exceed what was received. " : `${qty(Math.max(ok, 0))} ${unit?.code ?? ""} accepted into stock · `}
                    {short ? `${qty(num(l.ordered) - num(l.received))} ${unit?.code ?? ""} missing · ` : ""}
                    Value {formatMoney(Math.max(ok, 0) * (Number(l.unitCost) || 0))}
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

function ReceiptModal({ receipt, onClose, onChanged, onEdit }: {
  receipt: GoodsReceipt; onClose: () => void; onChanged: (r: GoodsReceipt) => void; onEdit: (r: GoodsReceipt) => void;
}) {
  const { authenticatedFetch, session } = useStaffSession();
  const { can } = useStoreAccess();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [cancelling, setCancelling] = useState(false);
  const [reason, setReason] = useState("");
  const [kind, setKind] = useState<ReceiptDocumentKind>("INVOICE");
  const [file, setFile] = useState<File | null>(null);
  const draft = receipt.status === "DRAFT";
  const mine = session?.user.id === receipt.recordedById;
  const canConfirm = can("store.stock.receive");
  const canEdit = draft && (canConfirm || mine);
  const canAttach = receipt.status !== "CANCELLED" && (canConfirm || (draft && mine));

  async function run(action: () => Promise<GoodsReceipt>, fallback: string) {
    setBusy(true);
    setError("");
    try {
      onChanged(await action());
      setCancelling(false);
      setFile(null);
    } catch (err) {
      setError(errorMessage(err, fallback));
      try { onChanged(await authenticatedFetch((s) => getReceipt(s, receipt.id))); } catch { /* keep what we have */ }
    } finally {
      setBusy(false);
    }
  }

  async function download(action: () => Promise<{ blob: Blob; filename: string }>) {
    try {
      saveDownloadedFile(await action());
    } catch (err) {
      setError(errorMessage(err, "Download failed"));
    }
  }

  return (
    <Modal open title={`Goods received ${receipt.number}`} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onClose}>Close</button>
          <button type="button" className="btn btn-secondary btn-sm" onClick={() => void download(() => authenticatedFetch((s) => downloadReceiptPdf(s, receipt.id, receipt.number)))}>
            <Icon name="download" size={14} /> Receipt PDF
          </button>
          {canEdit ? <button type="button" className="btn btn-secondary btn-sm" onClick={() => onEdit(receipt)} disabled={busy}>Edit</button> : null}
          {draft && canEdit ? <button type="button" className="btn btn-danger btn-sm" onClick={() => setCancelling(true)} disabled={busy}>Cancel delivery</button> : null}
          {draft && canConfirm ? (
            <button type="button" className="btn btn-primary btn-sm" disabled={busy}
              onClick={() => void run(() => authenticatedFetch((s) => confirmReceipt(s, receipt.id, receipt.version)), "Could not confirm the delivery")}>
              Confirm and add to stock
            </button>
          ) : null}
        </>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        {draft ? <p className="alert alert-warning">Awaiting confirmation: nothing has been added to stock yet.</p> : null}
        <dl className="grid gap-2 sm:grid-cols-2">
          <Detail label="Status" value={<StoreBadge status={receipt.status} />} />
          <Detail label="Store" value={receipt.storeName} />
          <Detail label="Supplier" value={receipt.supplierId ? <Link className="hover:text-brand" href={`/store/suppliers?id=${receipt.supplierId}`}>{receipt.supplier}</Link> : receipt.supplier} />
          <Detail label="Invoice" value={receipt.invoiceNo} />
          <Detail label="Delivery note" value={receipt.deliveryNoteNo} />
          <Detail label="Date received" value={receipt.receivedOn ? formatDate(receipt.receivedOn) : null} />
          <Detail label="Received by" value={receipt.receivedByName} />
          <Detail label="Recorded by" value={receipt.recordedByName} />
          <Detail label="Confirmed" value={receipt.confirmedAt ? `${formatDateTime(receipt.confirmedAt)} by ${receipt.confirmedByName ?? "—"}` : null} />
          {receipt.cancelledAt ? <Detail label="Cancelled" value={`${formatDateTime(receipt.cancelledAt)} by ${receipt.cancelledByName ?? "—"}: ${receipt.cancelReason ?? ""}`} /> : null}
        </dl>
        <div className="overflow-x-auto">
          <table className="data-table text-sm">
            <thead>
              <tr>
                <th>Item</th><th className="text-right">Ordered</th><th className="text-right">Received</th><th className="text-right">Damaged</th>
                <th className="text-right">Rejected</th><th className="text-right">Accepted</th><th className="text-right">Price</th><th className="text-right">Value</th>
              </tr>
            </thead>
            <tbody>
              {receipt.lines.map((l) => (
                <tr key={l.lineNo}>
                  <td>
                    {l.itemName}
                    <p className="text-xs text-ink-muted">
                      {l.sku}{l.batchNo ? ` · batch ${l.batchNo}` : ""}{l.expiryDate ? ` · expires ${formatDate(l.expiryDate)}` : ""}
                      {l.suppliesKitchen ? " · kitchen ingredient" : ""}
                    </p>
                    {l.remarks ? <p className="text-xs text-ink-soft">{l.remarks}</p> : null}
                  </td>
                  <td className="text-right tabular">{qty(l.quantityOrdered)}</td>
                  <td className="text-right tabular">{qty(l.quantityReceived)} {l.unitCode}</td>
                  <td className={`text-right tabular ${l.quantityDamaged > 0 ? "text-danger" : ""}`}>{qty(l.quantityDamaged)}</td>
                  <td className={`text-right tabular ${l.quantityRejected > 0 ? "text-danger" : ""}`}>{qty(l.quantityRejected)}</td>
                  <td className="text-right tabular font-semibold">
                    {qty(l.quantity)}{l.unitCode !== l.baseUnitCode ? <p className="text-xs text-ink-muted">{qty(l.quantityBase)} {l.baseUnitCode}</p> : null}
                    {l.quantityMissing > 0 ? <p className="text-xs text-warning-on">{qty(l.quantityMissing)} missing</p> : null}
                  </td>
                  <td className="text-right tabular">{formatMoney(l.unitCost)}</td>
                  <td className="text-right tabular">{formatMoney(l.lineValue)}</td>
                </tr>
              ))}
            </tbody>
            <tfoot><tr><td colSpan={7} className="text-right font-semibold">Total accepted</td><td className="text-right tabular font-semibold">{formatMoney(receipt.totalValue)}</td></tr></tfoot>
          </table>
        </div>
        {receipt.notes ? <p className="text-sm text-ink-soft">{receipt.notes}</p> : null}

        <section className="grid gap-2">
          <h3 className="text-sm font-semibold">Attachments</h3>
          {receipt.documents.length === 0 ? <p className="text-sm text-ink-muted">No invoice or delivery note attached.</p> : (
            <ul className="grid gap-1">
              {receipt.documents.map((d) => (
                <li key={d.id} className="flex items-center justify-between gap-2 text-sm">
                  <span>{d.kind.replace("_", " ").toLowerCase()} · {d.fileName}<span className="text-xs text-ink-muted"> · {d.uploadedByName ?? "—"}, {formatDateTime(d.uploadedAt)}</span></span>
                  <button type="button" className="btn btn-ghost btn-sm" onClick={() => void download(() => authenticatedFetch((s) => downloadReceiptDocument(s, receipt.id, d)))}>
                    <Icon name="download" size={14} /> Download
                  </button>
                </li>
              ))}
            </ul>
          )}
          {canAttach ? (
            <div className="grid gap-2 sm:grid-cols-[minmax(0,1fr)_minmax(0,2fr)_auto] sm:items-end">
              <Field label="Kind">
                <select className="select" value={kind} onChange={(e) => setKind(e.target.value as ReceiptDocumentKind)}>
                  <option value="INVOICE">Invoice</option>
                  <option value="DELIVERY_NOTE">Delivery note</option>
                  <option value="OTHER">Other</option>
                </select>
              </Field>
              <Field label="File" hint="PDF, PNG or JPEG, up to 5 MB">
                <input className="input" type="file" accept="application/pdf,image/png,image/jpeg" onChange={(e) => setFile(e.target.files?.[0] ?? null)} />
              </Field>
              <button type="button" className="btn btn-secondary btn-md" disabled={busy || !file}
                onClick={() => file && void run(() => authenticatedFetch((s) => attachReceiptDocument(s, receipt.id, kind, file)), "Could not attach the file")}>
                Attach
              </button>
            </div>
          ) : null}
        </section>

        {cancelling ? (
          <div className="grid gap-2 rounded-lg border border-line p-3">
            <Field label="Why is this delivery being cancelled?">
              <textarea className="input" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} maxLength={500} />
            </Field>
            <div className="flex justify-end gap-2">
              <button type="button" className="btn btn-secondary btn-sm" onClick={() => setCancelling(false)} disabled={busy}>Keep it</button>
              <button type="button" className="btn btn-danger btn-sm" disabled={busy || !reason.trim()}
                onClick={() => void run(() => authenticatedFetch((s) => cancelReceipt(s, receipt.id, { reason: reason.trim(), version: receipt.version })), "Could not cancel the delivery")}>
                Cancel delivery
              </button>
            </div>
          </div>
        ) : null}
      </div>
    </Modal>
  );
}
