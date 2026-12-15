"use client";

import Link from "next/link";
import { Suspense, useCallback, useEffect, useState } from "react";
import { EmptyState, ErrorState, PageHeader } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { Pager, SearchBox, StoreBadge, StoreTabs, TableSkeleton, errorMessage, formatDateTime, useDebounced } from "@/features/store/ui";
import {
  DOCUMENT_STATUS_LABELS, getStores, qty, getWaybills, type Page, type Store, type WaybillDocumentStatus, type WaybillFilters, type WaybillStatus,
  type WaybillSummary,
} from "@/lib/storeApi";
import { useSearchParams } from "next/navigation";

export default function WaybillsPage() {
  return (
    <Suspense fallback={<TableSkeleton />}>
      <WaybillsList />
    </Suspense>
  );
}

function WaybillsList() {
  const { authenticatedFetch } = useStaffSession();
  const [search, setSearch] = useState("");
  const q = useDebounced(search);
  const params = useSearchParams();
  const [filters, setFilters] = useState<WaybillFilters>({
    page: 0, size: 25, documentStatus: (params.get("documentStatus") ?? "") as WaybillDocumentStatus | "",
  });
  const [data, setData] = useState<Page<WaybillSummary> | null>(null);
  const [stores, setStores] = useState<Store[]>([]);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    void authenticatedFetch((s) => getStores(s)).then(setStores).catch(() => setStores([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      setData(await authenticatedFetch((s) => getWaybills(s, { ...filters, q })));
    } catch (err) {
      setError(errorMessage(err, "Could not load waybills"));
    } finally {
      setLoading(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [filters, q]);

  useEffect(() => { void load(); }, [load]);
  const set = (patch: Partial<WaybillFilters>) => setFilters((f) => ({ ...f, ...patch, page: patch.page ?? 0 }));

  return (
    <div className="grid gap-6">
      <PageHeader eyebrow="Store & Inventory" title="Waybills" icon="note"
        description="Every stock issue produces a waybill. The recipient signs it; a signed waybill never changes." />
      <StoreTabs />
      <section className="panel grid gap-4">
        <div className="grid gap-3 md:grid-cols-[minmax(0,2fr)_repeat(5,minmax(0,1fr))]">
          <SearchBox value={search} onChange={setSearch} placeholder="Waybill, requisition or recipient" />
          <select className="select" aria-label="Status" value={filters.status ?? ""} onChange={(e) => set({ status: e.target.value as WaybillStatus | "" })}>
            <option value="">Any status</option>
            <option value="PENDING_ACKNOWLEDGEMENT">Awaiting signature</option>
            <option value="ACKNOWLEDGED">Signed</option>
            <option value="REVERSED">Reversed</option>
          </select>
          <select className="select" aria-label="Signed copy" value={filters.documentStatus ?? ""}
            onChange={(e) => set({ documentStatus: e.target.value as WaybillDocumentStatus | "" })}>
            <option value="">Any paperwork</option>
            {(["AWAITING_SIGNED_COPY", "SIGNED_COPY_UPLOADED", "COMPLETED", "NOT_REQUIRED"] as WaybillDocumentStatus[]).map((d) => (
              <option key={d} value={d}>{DOCUMENT_STATUS_LABELS[d]}</option>
            ))}
          </select>
          <select className="select" aria-label="Store" value={filters.storeId ?? ""} onChange={(e) => set({ storeId: e.target.value || undefined })}>
            <option value="">All stores</option>
            {stores.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
          </select>
          <input className="input" type="date" aria-label="Issued from" value={filters.from ?? ""} onChange={(e) => set({ from: e.target.value || undefined })} />
          <input className="input" type="date" aria-label="Issued to" value={filters.to ?? ""} onChange={(e) => set({ to: e.target.value || undefined })} />
        </div>
        <div className="flex flex-wrap gap-4 text-sm text-ink-soft">
          <label className="flex items-center gap-2"><input type="checkbox" checked={!!filters.mine} onChange={(e) => set({ mine: e.target.checked })} /> Issued to me</label>
          <label className="flex items-center gap-2"><input type="checkbox" checked={!!filters.returnablesOnly} onChange={(e) => set({ returnablesOnly: e.target.checked })} /> With returnable items</label>
        </div>

        {error ? <ErrorState message={error} onRetry={load} /> : !data && loading ? <TableSkeleton /> : data && data.items.length === 0 ? (
          <EmptyState icon="note" title="No waybills found" />
        ) : data ? (
          <>
            <div className={`overflow-x-auto ${loading ? "opacity-60" : ""}`}>
              <table className="data-table">
                <thead><tr><th>Waybill</th><th>Requisition</th><th>Department</th><th>Recipient</th><th>Issued</th><th className="text-right">Lines</th><th className="text-right">Outstanding</th><th>Status</th></tr></thead>
                <tbody>
                  {data.items.map((w) => (
                    <tr key={w.id}>
                      <td><Link href={`/store/waybills/${w.id}`} className="font-semibold text-ink hover:text-brand tabular">{w.number}</Link><p className="text-xs text-ink-muted">{w.storeName}</p></td>
                      <td><Link href={`/store/requisitions/${w.requisitionId}`} className="tabular hover:text-brand">{w.requisitionNo}</Link></td>
                      <td>{w.departmentName}</td>
                      <td>{w.recipientName}</td>
                      <td>{formatDateTime(w.issuedAt)}<p className="text-xs text-ink-muted">by {w.issuedByName}</p></td>
                      <td className="text-right tabular">{w.lineCount}{w.returnableLines ? <p className="text-xs text-warning-on">{w.returnableLines} returnable</p> : null}</td>
                      <td className="text-right tabular">{w.returnableLines ? qty(w.outstandingQty) : "—"}</td>
                      <td>
                        <StoreBadge status={w.status} />
                        {w.documentStatus !== "NOT_REQUIRED" ? <p className="mt-1"><StoreBadge status={w.documentStatus} /></p> : null}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <Pager page={data.page} size={data.size} total={data.total} onPage={(page) => set({ page })} />
          </>
        ) : null}
      </section>
    </div>
  );
}
