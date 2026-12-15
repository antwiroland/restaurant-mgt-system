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
  Detail, Field, Pager, SearchBox, StoreBadge, StoreGuard, StoreTabs, TableSkeleton, errorMessage, formatDate, formatDateTime, useDebounced,
} from "@/features/store/ui";
import { saveDownloadedFile } from "@/lib/apiClient";
import { formatMoney } from "@/lib/brand";
import {
  downloadReceiptDocument, getSupplier, getSuppliers, qty, saveSupplier, setSupplierActive,
  type Page, type Supplier, type SupplierDetail, type SupplierInput,
} from "@/lib/storeApi";

const SUPPLIER_ACCESS = ["store.supplier.view", "store.supplier.manage", "store.stock.receive", "store.receipt.create", "store.reports.view"];

export default function SuppliersPage() {
  return (
    <StoreGuard anyOf={SUPPLIER_ACCESS} title="Supplier access required">
      <Suspense fallback={<TableSkeleton />}>
        <Suppliers />
      </Suspense>
    </StoreGuard>
  );
}

function Suppliers() {
  const params = useSearchParams();
  const { authenticatedFetch } = useStaffSession();
  const { can } = useStoreAccess();
  const [search, setSearch] = useState("");
  const q = useDebounced(search);
  const [status, setStatus] = useState<"" | "active" | "inactive">("");
  const [page, setPage] = useState(0);
  const [data, setData] = useState<Page<Supplier> | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [editing, setEditing] = useState<Supplier | null | undefined>(undefined);
  const [viewing, setViewing] = useState<string | null>(params.get("id"));
  const canManage = can("store.supplier.manage");

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      setData(await authenticatedFetch((s) => getSuppliers(s, {
        q: q || undefined, active: status === "" ? undefined : status === "active", page, size: 25,
      })));
    } catch (err) {
      setError(errorMessage(err, "Could not load suppliers"));
    } finally {
      setLoading(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [q, status, page]);

  useEffect(() => { void load(); }, [load]);

  return (
    <div className="grid gap-6">
      <PageHeader eyebrow="Store & Inventory" title="Suppliers" icon="scooter"
        description="The businesses that deliver to the store, with everything they have supplied, their invoices and delivery documents."
        actions={canManage ? (
          <button type="button" className="btn btn-primary btn-md" onClick={() => setEditing(null)}>
            <Icon name="plus" size={16} /> Register supplier
          </button>
        ) : undefined} />
      <StoreTabs />
      <section className="panel grid gap-4">
        <div className="grid gap-3 md:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]">
          <SearchBox value={search} onChange={(v) => { setSearch(v); setPage(0); }} placeholder="Name, contact, phone or tax ID" />
          <select className="select" aria-label="Status" value={status} onChange={(e) => { setStatus(e.target.value as typeof status); setPage(0); }}>
            <option value="">Active and inactive</option>
            <option value="active">Active</option>
            <option value="inactive">Inactive</option>
          </select>
        </div>
        {error ? <ErrorState message={error} onRetry={load} /> : !data && loading ? <TableSkeleton /> : data && data.items.length === 0 ? (
          <EmptyState icon="scooter" title="No suppliers" description={canManage ? "Register the suppliers who deliver to your stores." : undefined} />
        ) : data ? (
          <>
            <div className={`overflow-x-auto ${loading ? "opacity-60" : ""}`}>
              <table className="data-table">
                <thead><tr><th>Supplier</th><th>Contact</th><th>Tax ID</th><th>Status</th><th /></tr></thead>
                <tbody>
                  {data.items.map((s) => (
                    <tr key={s.id}>
                      <td><button type="button" className="font-semibold hover:text-brand" onClick={() => setViewing(s.id)}>{s.name}</button></td>
                      <td>{s.contactPerson ?? "—"}<p className="text-xs text-ink-muted">{[s.phone, s.email].filter(Boolean).join(" · ")}</p></td>
                      <td className="tabular">{s.taxId ?? "—"}</td>
                      <td><span className={`badge badge-dot ${s.active ? "badge-success" : "badge-neutral"}`}>{s.active ? "Active" : "Inactive"}</span></td>
                      <td className="text-right">
                        {canManage ? <button type="button" className="btn btn-ghost btn-sm" onClick={() => setEditing(s)}>Edit</button> : null}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <Pager page={data.page} size={data.size} total={data.total} onPage={setPage} />
          </>
        ) : null}
      </section>
      <SupplierDrawer supplier={editing} onClose={() => setEditing(undefined)}
        onSaved={(s) => { setEditing(undefined); setViewing(s.id); void load(); }} />
      {viewing ? (
        <SupplierModal id={viewing} canManage={canManage} onClose={() => setViewing(null)}
          onEdit={(s) => { setViewing(null); setEditing(s); }} onChanged={() => void load()} />
      ) : null}
    </div>
  );
}

const EMPTY: SupplierInput = { name: "", contactPerson: "", phone: "", email: "", address: "", taxId: "", notes: "" };

function SupplierDrawer({ supplier, onClose, onSaved }: { supplier: Supplier | null | undefined; onClose: () => void; onSaved: (s: Supplier) => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [draft, setDraft] = useState<SupplierInput>(EMPTY);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const open = supplier !== undefined;

  useEffect(() => {
    if (!open) return;
    setError("");
    setDraft(supplier ? {
      name: supplier.name, contactPerson: supplier.contactPerson ?? "", phone: supplier.phone ?? "", email: supplier.email ?? "",
      address: supplier.address ?? "", taxId: supplier.taxId ?? "", notes: supplier.notes ?? "",
    } : EMPTY);
  }, [open, supplier]);

  const set = (patch: Partial<SupplierInput>) => setDraft((d) => ({ ...d, ...patch }));
  const blank = (v: string | null | undefined) => (v && v.trim() ? v.trim() : null);

  async function save() {
    setBusy(true);
    setError("");
    try {
      onSaved(await authenticatedFetch((s) => saveSupplier(s, supplier?.id ?? null, {
        name: draft.name.trim(), contactPerson: blank(draft.contactPerson), phone: blank(draft.phone), email: blank(draft.email),
        address: blank(draft.address), taxId: blank(draft.taxId), notes: blank(draft.notes), version: supplier?.version,
      })));
    } catch (err) {
      setError(errorMessage(err, "Could not save the supplier"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Drawer open={open} title={supplier ? `Edit ${supplier.name}` : "Register supplier"} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-md" onClick={onClose} disabled={busy}>Cancel</button>
          <button type="button" className="btn btn-primary btn-md" onClick={() => void save()} disabled={busy || !draft.name.trim()}>
            {busy ? "Saving…" : "Save supplier"}
          </button>
        </>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <Field label="Supplier name"><input className="input" value={draft.name} onChange={(e) => set({ name: e.target.value })} maxLength={160} /></Field>
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="Contact person"><input className="input" value={draft.contactPerson ?? ""} onChange={(e) => set({ contactPerson: e.target.value })} maxLength={160} /></Field>
          <Field label="Phone"><input className="input" type="tel" value={draft.phone ?? ""} onChange={(e) => set({ phone: e.target.value })} maxLength={30} /></Field>
          <Field label="Email"><input className="input" type="email" value={draft.email ?? ""} onChange={(e) => set({ email: e.target.value })} maxLength={160} /></Field>
          <Field label="Tax ID"><input className="input" value={draft.taxId ?? ""} onChange={(e) => set({ taxId: e.target.value })} maxLength={60} /></Field>
        </div>
        <Field label="Address"><textarea className="input" rows={2} value={draft.address ?? ""} onChange={(e) => set({ address: e.target.value })} maxLength={500} /></Field>
        <Field label="Notes"><textarea className="input" rows={2} value={draft.notes ?? ""} onChange={(e) => set({ notes: e.target.value })} maxLength={1000} /></Field>
      </div>
    </Drawer>
  );
}

function SupplierModal({ id, canManage, onClose, onEdit, onChanged }: {
  id: string; canManage: boolean; onClose: () => void; onEdit: (s: Supplier) => void; onChanged: () => void;
}) {
  const { authenticatedFetch } = useStaffSession();
  const [detail, setDetail] = useState<SupplierDetail | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [tab, setTab] = useState<"deliveries" | "items">("deliveries");

  const load = useCallback(async () => {
    try {
      setDetail(await authenticatedFetch((s) => getSupplier(s, id)));
    } catch (err) {
      setError(errorMessage(err, "Could not load the supplier"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);

  useEffect(() => { void load(); }, [load]);

  async function toggle() {
    if (!detail) return;
    setBusy(true);
    setError("");
    try {
      await authenticatedFetch((s) => setSupplierActive(s, id, !detail.supplier.active, { version: detail.supplier.version }));
      await load();
      onChanged();
    } catch (err) {
      setError(errorMessage(err, "Could not change the supplier's status"));
    } finally {
      setBusy(false);
    }
  }

  const s = detail?.supplier;
  return (
    <Modal open title={s ? s.name : "Supplier"} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onClose}>Close</button>
          {s ? <Link className="btn btn-secondary btn-sm" href={`/store/receiving?supplierId=${s.id}`}>All deliveries</Link> : null}
          {s && canManage ? (
            <>
              <button type="button" className="btn btn-secondary btn-sm" onClick={() => onEdit(s)} disabled={busy}>Edit</button>
              <button type="button" className={`btn btn-sm ${s.active ? "btn-danger" : "btn-primary"}`} onClick={() => void toggle()} disabled={busy}>
                {s.active ? "Deactivate" : "Activate"}
              </button>
            </>
          ) : null}
        </>
      )}>
      {error ? <p className="alert alert-danger mb-3" role="alert">{error}</p> : null}
      {!detail ? (error ? null : <TableSkeleton rows={4} />) : (
        <div className="grid gap-4">
          <dl className="grid gap-2 sm:grid-cols-2">
            <Detail label="Status" value={<span className={`badge badge-dot ${detail.supplier.active ? "badge-success" : "badge-neutral"}`}>{detail.supplier.active ? "Active" : "Inactive"}</span>} />
            <Detail label="Contact person" value={detail.supplier.contactPerson} />
            <Detail label="Phone" value={detail.supplier.phone} />
            <Detail label="Email" value={detail.supplier.email} />
            <Detail label="Tax ID" value={detail.supplier.taxId} />
            <Detail label="Address" value={detail.supplier.address} />
            <Detail label="Confirmed deliveries" value={`${detail.deliveries} · ${formatMoney(detail.totalValue)}`} />
            <Detail label="Last delivery" value={detail.lastDelivery ? formatDate(detail.lastDelivery) : null} />
          </dl>
          {detail.supplier.notes ? <p className="text-sm text-ink-soft">{detail.supplier.notes}</p> : null}
          <nav className="segmented" aria-label="Supplier history">
            <button type="button" aria-current={tab === "deliveries" ? "page" : undefined} onClick={() => setTab("deliveries")}>Deliveries and invoices</button>
            <button type="button" aria-current={tab === "items" ? "page" : undefined} onClick={() => setTab("items")}>Items supplied</button>
          </nav>
          {tab === "deliveries" ? (
            detail.history.length === 0 ? <p className="text-sm text-ink-muted">No deliveries yet.</p> : (
              <div className="overflow-x-auto">
                <table className="data-table text-sm">
                  <thead><tr><th>GRN</th><th>Status</th><th>Received</th><th>Invoice / note</th><th className="text-right">Value</th><th>Documents</th></tr></thead>
                  <tbody>
                    {detail.history.map((d) => (
                      <tr key={d.receiptId}>
                        <td className="tabular font-semibold">{d.number}{d.discrepancies ? <p className="text-xs text-warning-on">Discrepancies</p> : null}</td>
                        <td><StoreBadge status={d.status} /></td>
                        <td>{d.receivedOn ? formatDate(d.receivedOn) : formatDateTime(d.recordedAt)}<p className="text-xs text-ink-muted">{d.receivedByName ?? "—"}{d.branchName ? ` · ${d.branchName}` : ""}</p></td>
                        <td>{d.invoiceNo ?? "—"}<p className="text-xs text-ink-muted">{d.deliveryNoteNo ?? ""}</p></td>
                        <td className="text-right tabular">{formatMoney(d.totalValue)}</td>
                        <td>
                          {d.documents.length === 0 ? <span className="text-ink-muted">—</span> : d.documents.map((doc) => (
                            <button key={doc.id} type="button" className="btn btn-ghost btn-sm" title={doc.fileName}
                              onClick={() => void authenticatedFetch((s2) => downloadReceiptDocument(s2, d.receiptId, doc)).then(saveDownloadedFile)
                                .catch((err) => setError(errorMessage(err, "Download failed")))}>
                              <Icon name="download" size={14} /> {doc.kind.replace("_", " ").toLowerCase()}
                            </button>
                          ))}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )
          ) : detail.items.length === 0 ? <p className="text-sm text-ink-muted">Nothing confirmed from this supplier yet.</p> : (
            <div className="overflow-x-auto">
              <table className="data-table text-sm">
                <thead><tr><th>Item</th><th className="text-right">Accepted</th><th className="text-right">Damaged / rejected</th><th className="text-right">Value</th><th className="text-right">Last price</th><th>Last delivered</th></tr></thead>
                <tbody>
                  {detail.items.map((i) => (
                    <tr key={i.itemId}>
                      <td>{i.name}<p className="text-xs text-ink-muted">{i.sku} · {i.deliveries} deliveries</p></td>
                      <td className="text-right tabular">{qty(i.quantityAccepted)} {i.baseUnitCode}</td>
                      <td className="text-right tabular">{qty(i.quantityDamagedOrRejected)}</td>
                      <td className="text-right tabular">{formatMoney(i.value)}</td>
                      <td className="text-right tabular">{i.lastUnitCost === null ? "—" : formatMoney(i.lastUnitCost)}</td>
                      <td>{i.lastDelivered ? formatDate(i.lastDelivered) : "—"}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}
    </Modal>
  );
}
