"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Suspense, useCallback, useEffect, useState } from "react";
import { Icon } from "@/components/Icon";
import { EmptyState, ErrorState, PageHeader, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { RequisitionForm } from "@/features/store/RequisitionForm";
import { useStoreAccess } from "@/features/store/StoreAccessContext";
import { Pager, SearchBox, StoreBadge, StoreTabs, TableSkeleton, errorMessage, formatDate, formatDateTime, useDebounced } from "@/features/store/ui";
import {
  REQUISITION_STATUSES, getRequisitions, getStores,
  type Page, type RequisitionFilters, type RequisitionStatus, type RequisitionSummary, type Store,
} from "@/lib/storeApi";

export default function RequisitionsPage() {
  return (
    <Suspense fallback={<TableSkeleton />}>
      <Requisitions />
    </Suspense>
  );
}

type Scope = NonNullable<RequisitionFilters["scope"]>;

function Requisitions() {
  const { authenticatedFetch } = useStaffSession();
  const { can, access, loading: accessLoading } = useStoreAccess();
  const router = useRouter();
  const params = useSearchParams();
  const canApprove = can("store.requisition.approve", "store.requisition.endorse");
  const canIssue = can("store.issue");
  const wide = can("store.requisition.view_all", "store.requisition.approve", "store.issue", "store.audit.view");
  const [scope, setScope] = useState<Scope>((params.get("scope") as Scope) || "");
  const [search, setSearch] = useState("");
  const q = useDebounced(search);
  const [filters, setFilters] = useState<RequisitionFilters>({ page: 0, size: 25 });
  const [data, setData] = useState<Page<RequisitionSummary> | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [stores, setStores] = useState<Store[]>([]);
  const [creating, setCreating] = useState(params.get("new") === "1");

  useEffect(() => {
    if (!scope && access) setScope(canApprove ? "approvals" : canIssue ? "issue" : wide ? "all" : "mine");
  }, [access, scope, canApprove, canIssue, wide]);

  useEffect(() => {
    void authenticatedFetch((s) => getStores(s)).then(setStores).catch(() => setStores([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const load = useCallback(async () => {
    if (!scope) return;
    setLoading(true);
    setError("");
    try {
      setData(await authenticatedFetch((s) => getRequisitions(s, { ...filters, scope, q })));
    } catch (err) {
      setError(errorMessage(err, "Could not load requisitions"));
    } finally {
      setLoading(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [filters, scope, q]);

  useEffect(() => { void load(); }, [load]);
  const set = (patch: Partial<RequisitionFilters>) => setFilters((f) => ({ ...f, ...patch, page: patch.page ?? 0 }));

  if (accessLoading && !access) return <TableSkeleton />;

  const scopes: { key: Scope; label: string; show: boolean }[] = [
    { key: "approvals", label: "Waiting for my decision", show: canApprove },
    { key: "issue", label: "Ready to issue", show: canIssue },
    { key: "mine", label: "Raised by me", show: true },
    { key: "all", label: wide ? "All" : "All I can see", show: true },
  ];

  return (
    <div className="grid gap-6">
      <PageHeader
        eyebrow="Store & Inventory"
        title="Requisitions"
        icon="clipboard"
        description="Requests for stock from a department to a store. Stock only moves when the storekeeper issues it."
        actions={can("store.requisition.create") ? (
          <button type="button" className="btn btn-primary btn-md" onClick={() => setCreating(true)}><Icon name="plus" size={16} /> New requisition</button>
        ) : null}
      />
      <StoreTabs />

      <section className="panel grid gap-4">
        <div className="segmented flex-wrap" role="tablist" aria-label="Which requisitions">
          {scopes.filter((s) => s.show).map((s) => (
            <button key={s.key} type="button" role="tab" aria-selected={scope === s.key} onClick={() => { setScope(s.key); set({}); }}>{s.label}</button>
          ))}
        </div>
        <div className="grid gap-3 md:grid-cols-[minmax(0,2fr)_repeat(4,minmax(0,1fr))]">
          <SearchBox value={search} onChange={setSearch} placeholder="Requisition number or purpose" />
          <select className="select" aria-label="Status" value={filters.status ?? ""} onChange={(e) => set({ status: e.target.value as RequisitionStatus | "" })}>
            <option value="">Any status</option>
            {REQUISITION_STATUSES.map((s) => <option key={s} value={s}>{humanize(s)}</option>)}
          </select>
          <select className="select" aria-label="Store" value={filters.storeId ?? ""} onChange={(e) => set({ storeId: e.target.value || undefined })}>
            <option value="">All stores</option>
            {stores.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
          </select>
          <input className="input" type="date" aria-label="Raised from" value={filters.from ?? ""} onChange={(e) => set({ from: e.target.value || undefined })} />
          <input className="input" type="date" aria-label="Raised to" value={filters.to ?? ""} onChange={(e) => set({ to: e.target.value || undefined })} />
        </div>

        {error ? <ErrorState message={error} onRetry={load} /> : !data && loading ? <TableSkeleton /> : data && data.items.length === 0 ? (
          <EmptyState icon="clipboard" title={scope === "approvals" ? "Nothing is waiting for your decision" : scope === "issue" ? "Nothing is ready to issue" : "No requisitions found"} />
        ) : data ? (
          <>
            <div className={`overflow-x-auto ${loading ? "opacity-60" : ""}`}>
              <table className="data-table">
                <thead><tr><th>Requisition</th><th>Department</th><th>Store</th><th>Requested by</th><th>Needed by</th><th className="text-right">Lines</th><th>Status</th></tr></thead>
                <tbody>
                  {data.items.map((r) => (
                    <tr key={r.id}>
                      <td>
                        <Link href={`/store/requisitions/${r.id}`} className="font-semibold text-ink hover:text-brand tabular">{r.number}</Link>
                        <p className="max-w-xs truncate text-xs text-ink-muted">{r.purpose}</p>
                      </td>
                      <td>{r.departmentName}</td>
                      <td>{r.storeName}{r.branchName ? <p className="text-xs text-ink-muted">{r.branchName}</p> : null}</td>
                      <td>{r.requestedByName}<p className="text-xs text-ink-muted">{formatDateTime(r.submittedAt ?? r.createdAt)}</p></td>
                      <td>{formatDate(r.requiredDate)}</td>
                      <td className="text-right tabular">{r.lineCount}{r.hasReturnables ? <p className="text-xs text-warning-on">returnables</p> : null}</td>
                      <td><StoreBadge status={r.status} /><p className="text-xs text-ink-muted">{r.stage}</p></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <Pager page={data.page} size={data.size} total={data.total} onPage={(page) => set({ page })} />
          </>
        ) : null}
      </section>

      <RequisitionForm open={creating} stores={stores} onClose={() => setCreating(false)}
        onSaved={(d) => { setCreating(false); router.push(`/store/requisitions/${d.summary.id}`); }} />
    </div>
  );
}
