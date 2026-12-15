"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { Icon } from "@/components/Icon";
import { Skeleton } from "@/components/Skeleton";
import { EmptyState, ErrorState, PageHeader, StatCard, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { HBars } from "@/features/hr/report/charts";
import { StoreBadge, StoreGuard, StoreTabs, errorMessage, formatDate, formatDateTime } from "@/features/store/ui";
import { useStoreAccess } from "@/features/store/StoreAccessContext";
import { formatMoney } from "@/lib/brand";
import {
  getCategories, getDashboard, getDepartments, getStores, qty,
  type Category, type Dashboard, type DashboardFilters, type DepartmentOption, type Store,
} from "@/lib/storeApi";

export default function StoreDashboardPage() {
  return (
    <StoreGuard anyOf={["store.view", "store.reports.view", "store.audit.view"]}>
      <StoreDashboard />
    </StoreGuard>
  );
}

function StoreDashboard() {
  const { authenticatedFetch } = useStaffSession();
  const { can } = useStoreAccess();
  const [filters, setFilters] = useState<DashboardFilters>({});
  const [data, setData] = useState<Dashboard | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [stores, setStores] = useState<Store[]>([]);
  const [departments, setDepartments] = useState<DepartmentOption[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);

  useEffect(() => {
    void (async () => {
      try {
        const [s, d, c] = await Promise.all([
          authenticatedFetch((x) => getStores(x)),
          authenticatedFetch((x) => getDepartments(x)),
          authenticatedFetch((x) => getCategories(x)),
        ]);
        setStores(s);
        setDepartments(d);
        setCategories(c.filter((cat) => !cat.parentId));
      } catch {
        /* filters stay empty; the dashboard itself reports errors */
      }
    })();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const load = useCallback(async () => {
    setError("");
    setLoading(true);
    try {
      setData(await authenticatedFetch((s) => getDashboard(s, filters)));
    } catch (err) {
      setError(errorMessage(err, "Could not load the store dashboard"));
    } finally {
      setLoading(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [filters]);

  useEffect(() => { void load(); }, [load]);

  const set = (patch: Partial<DashboardFilters>) => setFilters((f) => ({ ...f, ...patch }));
  const branches = Array.from(new Map(stores.filter((s) => s.branchId).map((s) => [s.branchId as string, s.branchName ?? "Branch"])).entries());
  const t = data?.totals;

  return (
    <div className="grid gap-6">
      <PageHeader
        eyebrow="Store & Inventory"
        title="Store dashboard"
        icon="box"
        description="Stock on hand, requests waiting on someone, and returnable items still out."
        actions={can("store.requisition.create") ? (
          <Link href="/store/requisitions?new=1" className="btn btn-primary btn-md"><Icon name="plus" size={16} /> New requisition</Link>
        ) : null}
      />
      <StoreTabs />

      <section className="panel grid gap-3 md:grid-cols-6">
        {branches.length > 1 ? (
          <select className="select" aria-label="Branch" value={filters.branchId ?? ""} onChange={(e) => set({ branchId: e.target.value || undefined, storeId: undefined })}>
            <option value="">All my branches</option>
            {branches.map(([id, name]) => <option key={id} value={id}>{name}</option>)}
          </select>
        ) : null}
        <select className="select" aria-label="Store" value={filters.storeId ?? ""} onChange={(e) => set({ storeId: e.target.value || undefined })}>
          <option value="">All stores</option>
          {stores.filter((s) => !filters.branchId || s.branchId === filters.branchId).map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
        </select>
        <select className="select" aria-label="Department" value={filters.departmentId ?? ""} onChange={(e) => set({ departmentId: e.target.value || undefined })}>
          <option value="">All departments</option>
          {departments.map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
        </select>
        <select className="select" aria-label="Category" value={filters.categoryId ?? ""} onChange={(e) => set({ categoryId: e.target.value || undefined })}>
          <option value="">All categories</option>
          {categories.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
        </select>
        <input className="input" type="date" aria-label="From" value={filters.from ?? ""} onChange={(e) => set({ from: e.target.value || undefined })} />
        <input className="input" type="date" aria-label="To" value={filters.to ?? ""} onChange={(e) => set({ to: e.target.value || undefined })} />
      </section>

      {error ? <ErrorState message={error} onRetry={load} /> : null}
      {!data && loading ? (
        <div className="grid gap-4 md:grid-cols-4">{Array.from({ length: 8 }, (_, i) => <Skeleton key={i} className="h-28" />)}</div>
      ) : null}

      {t ? (
        <>
          <div className={`grid gap-4 sm:grid-cols-2 xl:grid-cols-4 ${loading ? "opacity-60" : ""}`}>
            <StatCard label="Stock value (available)" value={formatMoney(t.stockValue)} meta={`${t.activeItems} active items in ${t.stores} stores`} icon="cash" tone="brand" />
            <StatCard label="Low / out of stock" value={`${t.lowStock} / ${t.outOfStock}`} meta="At or below reorder level" icon="alert" tone={t.outOfStock ? "danger" : "gold"} />
            <StatCard label="Waiting for approval" value={t.pendingApproval + t.pendingEndorsement}
              meta={`${t.pendingManagerApproval} with managers · ${t.pendingStoreReview} with the store · ${t.pendingEndorsement} with departments · ${t.awaitingMyDecision} on you`} icon="clipboard" tone="info" />
            <StatCard label="Ready to issue" value={t.awaitingIssue} meta="Approved, not yet fully issued" icon="box" tone={t.awaitingIssue ? "gold" : "neutral"} />
            <StatCard label="Signed waybills outstanding" value={t.awaitingSignedCopy + t.signedCopiesToCheck}
              meta={`${t.awaitingSignedCopy} not uploaded · ${t.signedCopiesToCheck} to check`} icon="note" tone={t.awaitingSignedCopy + t.signedCopiesToCheck ? "gold" : "neutral"} />
            <StatCard label="Deliveries to confirm" value={t.draftDeliveries} meta="Recorded, not yet in stock" icon="download" tone={t.draftDeliveries ? "gold" : "neutral"} />
            <StatCard label="Returnables out" value={t.outstandingReturnables} meta={`${formatMoney(t.outstandingValue)} at cost · ${t.dueWithinTwoDays} due in 2 days`} icon="refresh" tone="sage" />
            <StatCard label="Overdue returnables" value={t.overdueReturnables} meta="Past their return date" icon="clock" tone={t.overdueReturnables ? "danger" : "neutral"} />
            <StatCard label="On loan value" value={formatMoney(t.onLoanValue)} meta="Returnable stock issued out" icon="box" />
            <StatCard label="Quarantine" value={t.quarantineItems} meta={`${formatMoney(t.quarantineValue)} damaged or under review`} icon="shield" tone={t.quarantineItems ? "gold" : "neutral"} />
            <StatCard label="Write-offs pending" value={t.pendingWriteOffs} meta="Waiting for approval" icon="note" tone={t.pendingWriteOffs ? "gold" : "neutral"} />
          </div>

          <div className="grid gap-4 xl:grid-cols-2">
            <section className="panel grid gap-3">
              <div className="flex items-center justify-between"><h2 className="heading-sm">Stock alerts</h2><Link href="/store/items?stock=LOW" className="text-sm text-brand">All items</Link></div>
              {data.stockAlerts.length === 0 ? <EmptyState compact icon="checkCircle" title="Nothing below reorder level" /> : (
                <table className="data-table">
                  <thead><tr><th>Item</th><th className="text-right">Available</th><th className="text-right">Reorder at</th><th>Status</th></tr></thead>
                  <tbody>
                    {data.stockAlerts.map((a) => (
                      <tr key={a.itemId}>
                        <td><Link href={`/store/items?q=${encodeURIComponent(a.sku)}`} className="font-semibold hover:text-brand">{a.name}</Link><p className="text-xs text-ink-muted">{a.sku}</p></td>
                        <td className="text-right tabular">{qty(a.available)} {a.unitCode}</td>
                        <td className="text-right tabular">{qty(a.reorderLevel ?? a.minLevel)}</td>
                        <td><StoreBadge status={a.status} /></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </section>

            <section className="panel grid gap-3">
              <div className="flex items-center justify-between"><h2 className="heading-sm">Recent deliveries</h2><Link href="/store/receiving" className="text-sm text-brand">All deliveries</Link></div>
              {data.recentDeliveries.length === 0 ? <EmptyState compact icon="download" title="No deliveries recorded" /> : (
                <table className="data-table">
                  <thead><tr><th>GRN</th><th>Supplier</th><th>Status</th><th className="text-right">Value</th></tr></thead>
                  <tbody>
                    {data.recentDeliveries.map((r) => (
                      <tr key={r.id}>
                        <td className="font-semibold tabular">{r.number}<p className="text-xs text-ink-muted">{r.receivedOn ? formatDate(r.receivedOn) : formatDate(r.receivedAt)}</p></td>
                        <td>{r.supplier}<p className="text-xs text-ink-muted">{r.invoiceNo ? `Invoice ${r.invoiceNo}` : r.storeName}</p></td>
                        <td><StoreBadge status={r.status} />{r.discrepancies ? <p className="text-xs text-warning-on">Discrepancies</p> : null}</td>
                        <td className="text-right tabular">{formatMoney(r.totalValue)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </section>

            <section className="panel grid gap-3">
              <div className="flex items-center justify-between"><h2 className="heading-sm">Overdue returnables</h2><Link href="/store/returns?state=overdue" className="text-sm text-brand">All overdue</Link></div>
              {data.overdue.length === 0 ? <EmptyState compact icon="checkCircle" title="No overdue returnable items" /> : (
                <table className="data-table">
                  <thead><tr><th>Item</th><th>Held by</th><th className="text-right">Outstanding</th><th>Due</th></tr></thead>
                  <tbody>
                    {data.overdue.map((o) => (
                      <tr key={o.id}>
                        <td className="font-semibold">{o.itemName}<p className="text-xs text-ink-muted">{o.waybillNo}</p></td>
                        <td>{o.recipientName}<p className="text-xs text-ink-muted">{o.departmentName}</p></td>
                        <td className="text-right tabular">{qty(o.qtyOutstanding)} {o.unitCode}</td>
                        <td><span className="text-danger-on">{formatDate(o.expectedReturnDate)}</span><p className="text-xs text-ink-muted">{o.daysOverdue} days late</p></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </section>

            <section className="panel grid gap-3">
              <h2 className="heading-sm">Requisitions by department</h2>
              <p className="text-xs text-ink-muted">{formatDate(data.from)} – {formatDate(data.to)}</p>
              {data.requisitionsByDepartment.length === 0 ? <EmptyState compact icon="clipboard" title="No requisitions in this period" /> : (
                <HBars data={data.requisitionsByDepartment} label="Requisitions" />
              )}
            </section>

            <section className="panel grid gap-3">
              <h2 className="heading-sm">Stock value by category</h2>
              {data.valueByCategory.length === 0 ? <EmptyState compact icon="box" title="No valued stock yet" /> : (
                <MoneyBars rows={data.valueByCategory} />
              )}
            </section>

            <section className="panel grid gap-3">
              <div className="flex items-center justify-between"><h2 className="heading-sm">Recent issues</h2><Link href="/store/waybills" className="text-sm text-brand">All waybills</Link></div>
              {data.recentIssues.length === 0 ? <EmptyState compact icon="note" title="No stock issued yet" /> : (
                <ul className="grid divide-y divide-line">
                  {data.recentIssues.map((w) => (
                    <li key={w.id} className="flex items-center justify-between gap-3 py-2 text-sm">
                      <span><Link href={`/store/waybills/${w.id}`} className="font-semibold hover:text-brand">{w.number}</Link><span className="text-ink-muted"> · {w.departmentName} · {w.recipientName}</span></span>
                      <span className="flex items-center gap-2"><StoreBadge status={w.status} /><span className="text-xs text-ink-muted">{formatDateTime(w.issuedAt)}</span></span>
                    </li>
                  ))}
                </ul>
              )}
            </section>

            <section className="panel grid gap-3">
              <div className="flex items-center justify-between"><h2 className="heading-sm">Recent movements</h2><Link href="/store/movements" className="text-sm text-brand">Ledger</Link></div>
              {data.recentMovements.length === 0 ? <EmptyState compact icon="book" title="No movements in this period" /> : (
                <ul className="grid divide-y divide-line">
                  {data.recentMovements.map((m) => (
                    <li key={m.id} className="flex items-center justify-between gap-3 py-2 text-sm">
                      <span><span className="font-semibold">{m.itemName}</span><span className="text-ink-muted"> · {humanize(m.type)}{m.referenceNo ? ` · ${m.referenceNo}` : ""}</span></span>
                      <span className={`tabular ${m.quantity < 0 ? "text-danger-on" : "text-success-on"}`}>{m.quantity > 0 ? "+" : ""}{qty(m.quantity)} {m.unitCode}</span>
                    </li>
                  ))}
                </ul>
              )}
            </section>
          </div>
        </>
      ) : null}
    </div>
  );
}

function MoneyBars({ rows }: { rows: { label: string; amount: number }[] }) {
  const max = Math.max(...rows.map((r) => Number(r.amount)), 1);
  return (
    <ul className="grid gap-2" aria-label="Stock value by category">
      {rows.map((r) => (
        <li key={r.label} className="grid gap-1 text-sm">
          <div className="flex justify-between gap-3"><span>{r.label}</span><span className="tabular text-ink-soft">{formatMoney(r.amount)}</span></div>
          <div className="h-2 rounded-full bg-muted"><div className="h-2 rounded-full bg-brand" style={{ width: `${(Number(r.amount) / max) * 100}%` }} /></div>
        </li>
      ))}
    </ul>
  );
}
