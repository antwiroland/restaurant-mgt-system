"use client";

import { useCallback, useEffect, useState } from "react";
import { Icon } from "@/components/Icon";
import { EmptyState, ErrorState, PageHeader } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { StoreGuard, StoreTabs, TableSkeleton, errorMessage } from "@/features/store/ui";
import { saveDownloadedFile } from "@/lib/apiClient";
import {
  exportReport, getCategories, getDepartments, getReport, getReportCatalogue, getStores, getSuppliers, type Supplier,
  type Category, type DashboardFilters, type DepartmentOption, type ReportFormat, type ReportInfo, type ReportTable, type ReportType, type Store,
} from "@/lib/storeApi";

const SUPPLIER_REPORTS: ReportType[] = ["RECEIPTS", "SUPPLIERS", "DAMAGED_EXPIRED"];

export default function StoreReportsPage() {
  return (
    <StoreGuard anyOf={["store.reports.view", "store.audit.view"]} title="Store reports access required">
      <Reports />
    </StoreGuard>
  );
}

function Reports() {
  const { authenticatedFetch } = useStaffSession();
  const [catalogue, setCatalogue] = useState<ReportInfo[]>([]);
  const [type, setType] = useState<ReportType>("STOCK_BALANCE");
  const [filters, setFilters] = useState<DashboardFilters>({});
  const [table, setTable] = useState<ReportTable | null>(null);
  const [stores, setStores] = useState<Store[]>([]);
  const [departments, setDepartments] = useState<DepartmentOption[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);
  const [suppliers, setSuppliers] = useState<Supplier[]>([]);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [exporting, setExporting] = useState<ReportFormat | null>(null);

  useEffect(() => {
    void (async () => {
      try {
        const [c, s, d, cat] = await Promise.all([
          authenticatedFetch((x) => getReportCatalogue(x)), authenticatedFetch((x) => getStores(x, { includeInactive: true })),
          authenticatedFetch((x) => getDepartments(x)), authenticatedFetch((x) => getCategories(x)),
        ]);
        setCatalogue(c);
        setStores(s);
        setDepartments(d);
        setCategories(cat.filter((x) => !x.parentId));
        void authenticatedFetch((x) => getSuppliers(x, { size: 500 })).then((p) => setSuppliers(p.items)).catch(() => setSuppliers([]));
      } catch (err) {
        setError(errorMessage(err, "Could not load the report list"));
      }
    })();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      setTable(await authenticatedFetch((s) => getReport(s, type, filters)));
    } catch (err) {
      setError(errorMessage(err, "Could not build the report"));
    } finally {
      setLoading(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [type, filters]);

  useEffect(() => { void load(); }, [load]);

  async function download(format: ReportFormat) {
    setExporting(format);
    setError("");
    try {
      saveDownloadedFile(await authenticatedFetch((s) => exportReport(s, type, format, filters)));
    } catch (err) {
      setError(errorMessage(err, "Could not export the report"));
    } finally {
      setExporting(null);
    }
  }

  const info = catalogue.find((c) => c.type === type);
  const set = (patch: Partial<DashboardFilters>) => setFilters((f) => ({ ...f, ...patch }));

  return (
    <div className="grid gap-6">
      <PageHeader eyebrow="Store & Inventory" title="Store reports" icon="download"
        description="Preview a report, then export it. Exports contain exactly what you can see here."
        actions={(
          <>
            {(["CSV", "XLSX", "PDF"] as ReportFormat[]).map((f) => (
              <button key={f} type="button" className="btn btn-secondary btn-md" onClick={() => void download(f)} disabled={exporting !== null || !table}>
                <Icon name="download" size={16} /> {exporting === f ? "Exporting…" : f === "XLSX" ? "Excel" : f}
              </button>
            ))}
          </>
        )} />
      <StoreTabs />
      <section className="panel grid gap-3 md:grid-cols-6">
        <select className="select md:col-span-2" aria-label="Report" value={type} onChange={(e) => setType(e.target.value as ReportType)}>
          {catalogue.map((c) => <option key={c.type} value={c.type}>{c.title}</option>)}
        </select>
        <select className="select" aria-label="Store" value={filters.storeId ?? ""} onChange={(e) => set({ storeId: e.target.value || undefined })}>
          <option value="">All stores</option>
          {stores.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
        </select>
        {SUPPLIER_REPORTS.includes(type) ? (
          <select className="select" aria-label="Supplier" value={filters.supplierId ?? ""} onChange={(e) => set({ supplierId: e.target.value || undefined })}>
            <option value="">All suppliers</option>
            {suppliers.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
          </select>
        ) : null}
        {info?.dated || type.includes("RETURNABLES") || type === "OUTSTANDING_WAYBILLS" ? (
          <select className="select" aria-label="Department" value={filters.departmentId ?? ""} onChange={(e) => set({ departmentId: e.target.value || undefined })}>
            <option value="">All departments</option>
            {departments.map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
          </select>
        ) : (
          <select className="select" aria-label="Category" value={filters.categoryId ?? ""} onChange={(e) => set({ categoryId: e.target.value || undefined })}>
            <option value="">All categories</option>
            {categories.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
          </select>
        )}
        {info?.dated ? (
          <>
            <input className="input" type="date" aria-label="From" value={filters.from ?? ""} onChange={(e) => set({ from: e.target.value || undefined })} />
            <input className="input" type="date" aria-label="To" value={filters.to ?? ""} onChange={(e) => set({ to: e.target.value || undefined })} />
          </>
        ) : null}
      </section>
      {error ? <ErrorState message={error} onRetry={load} /> : null}
      <section className="panel grid gap-3">
        {!table && loading ? <TableSkeleton /> : table ? (
          <>
            <div className="flex flex-wrap items-baseline justify-between gap-2">
              <h2 className="heading-sm">{table.title}</h2>
              <p className="text-xs text-ink-muted">{table.subtitle.join(" · ")}</p>
            </div>
            {table.totals.length ? <p className="text-sm text-ink-soft">{table.totals.join(" · ")}</p> : null}
            {table.rows.length === 0 ? <EmptyState icon="chart" title="Nothing to report for these filters" /> : (
              <div className={`max-h-[60vh] overflow-auto ${loading ? "opacity-60" : ""}`}>
                <table className="data-table text-sm">
                  <thead><tr>{table.columns.map((c) => <th key={c} className="whitespace-nowrap">{c}</th>)}</tr></thead>
                  <tbody>
                    {table.rows.slice(0, 500).map((row, i) => (
                      <tr key={i}>{row.map((cell, j) => <td key={j} className={typeof cell === "number" ? "text-right tabular" : ""}>{cell === null ? "" : String(cell)}</td>)}</tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
            {table.rows.length > 500 ? <p className="text-xs text-ink-muted">Showing the first 500 of {table.rows.length} rows. Export to see them all.</p> : null}
          </>
        ) : null}
      </section>
    </div>
  );
}
