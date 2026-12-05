"use client";

import { useCallback, useEffect, useState } from "react";
import { EmptyState, ErrorState, PageHeader, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { Pager, SearchBox, StoreGuard, StoreTabs, TableSkeleton, errorMessage, formatDateTime, useDebounced } from "@/features/store/ui";
import { MOVEMENT_TYPES, getMovements, getStores, qty, type Movement, type MovementFilters, type MovementType, type Page, type Store } from "@/lib/storeApi";

export default function MovementsPage() {
  return (
    <StoreGuard anyOf={["store.view", "store.audit.view"]}>
      <Ledger />
    </StoreGuard>
  );
}

function Ledger() {
  const { authenticatedFetch } = useStaffSession();
  const [reference, setReference] = useState("");
  const ref = useDebounced(reference);
  const [filters, setFilters] = useState<MovementFilters>({ page: 0, size: 50 });
  const [data, setData] = useState<Page<Movement> | null>(null);
  const [stores, setStores] = useState<Store[]>([]);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    void authenticatedFetch((s) => getStores(s, { includeInactive: true })).then(setStores).catch(() => setStores([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      setData(await authenticatedFetch((s) => getMovements(s, { ...filters, reference: ref })));
    } catch (err) {
      setError(errorMessage(err, "Could not load the ledger"));
    } finally {
      setLoading(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [filters, ref]);

  useEffect(() => { void load(); }, [load]);
  const set = (patch: Partial<MovementFilters>) => setFilters((f) => ({ ...f, ...patch, page: patch.page ?? 0 }));

  return (
    <div className="grid gap-6">
      <PageHeader eyebrow="Store & Inventory" title="Stock ledger" icon="book"
        description="Every change to stock, with the balance before and after. Entries are permanent; mistakes are corrected with a new entry." />
      <StoreTabs />
      <section className="panel grid gap-4">
        <div className="grid gap-3 md:grid-cols-[minmax(0,2fr)_repeat(4,minmax(0,1fr))]">
          <SearchBox value={reference} onChange={setReference} placeholder="Reference (REQ-, WB-, RET-, WO-, ADJ-)" />
          <select className="select" aria-label="Store" value={filters.storeId ?? ""} onChange={(e) => set({ storeId: e.target.value || undefined })}>
            <option value="">All stores</option>
            {stores.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
          </select>
          <select className="select" aria-label="Movement type" value={filters.type ?? ""} onChange={(e) => set({ type: e.target.value as MovementType | "" })}>
            <option value="">All movement types</option>
            {MOVEMENT_TYPES.map((t) => <option key={t} value={t}>{humanize(t)}</option>)}
          </select>
          <input className="input" type="date" aria-label="From" value={filters.from ?? ""} onChange={(e) => set({ from: e.target.value || undefined })} />
          <input className="input" type="date" aria-label="To" value={filters.to ?? ""} onChange={(e) => set({ to: e.target.value || undefined })} />
        </div>
        {error ? <ErrorState message={error} onRetry={load} /> : !data && loading ? <TableSkeleton /> : data && data.items.length === 0 ? (
          <EmptyState icon="book" title="No movements match" />
        ) : data ? (
          <>
            <div className={`overflow-x-auto ${loading ? "opacity-60" : ""}`}>
              <table className="data-table text-sm">
                <thead><tr><th>When</th><th>Reference</th><th>Type</th><th>Item</th><th>Store</th><th>Stock</th><th className="text-right">Change</th><th className="text-right">Before</th><th className="text-right">After</th><th>By</th><th>Reason</th></tr></thead>
                <tbody>
                  {data.items.map((m) => (
                    <tr key={m.id}>
                      <td className="whitespace-nowrap">{formatDateTime(m.createdAt)}</td>
                      <td className="tabular">{m.referenceNo ?? "—"}</td>
                      <td>{humanize(m.type)}</td>
                      <td>{m.itemName}<p className="text-xs text-ink-muted">{m.sku}</p></td>
                      <td>{m.storeName}{m.departmentName ? <p className="text-xs text-ink-muted">{m.departmentName}</p> : null}</td>
                      <td>{humanize(m.state)}</td>
                      <td className={`text-right tabular font-semibold ${m.quantity < 0 ? "text-danger-on" : "text-success-on"}`}>{m.quantity > 0 ? "+" : ""}{qty(m.quantity)} {m.unitCode}</td>
                      <td className="text-right tabular">{qty(m.previousBalance)}</td>
                      <td className="text-right tabular">{qty(m.resultingBalance)}</td>
                      <td>{m.actorName ?? "—"}</td>
                      <td className="max-w-xs text-ink-soft">{m.reason ?? ""}</td>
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
