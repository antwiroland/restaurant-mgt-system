"use client";

import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { Suspense, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Icon } from "@/components/Icon";
import { Skeleton } from "@/components/Skeleton";
import { Spinner } from "@/components/Spinner";
import { EmptyState, ErrorState } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { Pager, SearchBox, useDebounced } from "@/features/store/ui";
import {
  getSettingsAccess,
  searchAccessStaff,
  setSettingsAccess,
  type AccessStaffFilters,
  type AccessStaffPage,
  type AccessStaffRow,
  type GrantsView,
} from "@/lib/settingsApi";
import { Panel, SelectField } from "./SettingsForm";

const PAGE_SIZE = 20;
type Filters = Required<Pick<AccessStaffFilters, "role" | "status" | "departmentId" | "access">> & { page: number };

/** Reads the search and filters from the address bar, so they survive going to another page and coming back. */
function filtersFrom(params: URLSearchParams): Filters {
  const status = params.get("status");
  const access = params.get("access");
  return {
    role: params.get("role") ?? "",
    status: status === "ACTIVE" || status === "INACTIVE" ? status : "",
    departmentId: params.get("department") ?? "",
    access: access === "GRANTED" || access === "NONE" ? access : "",
    page: Math.max(0, Number(params.get("page") ?? 0) || 0),
  };
}

export function AccessSection() {
  return (
    <Suspense fallback={<Skeleton className="h-48" />}>
      <AccessScreen />
    </Suspense>
  );
}

function AccessScreen() {
  const { authenticatedFetch } = useStaffSession();
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const [search, setSearch] = useState(() => params?.get("q") ?? "");
  const q = useDebounced(search.trim());
  const [filters, setFilters] = useState<Filters>(() => filtersFrom(new URLSearchParams(params?.toString() ?? "")));
  const [data, setData] = useState<AccessStaffPage | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [grants, setGrants] = useState<GrantsView | null>(null);
  const [grantsError, setGrantsError] = useState("");
  const [editing, setEditing] = useState<AccessStaffRow | null>(null);
  const requestId = useRef(0);

  // keep the address bar in step with the search, so Back and reloading keep the same view
  useEffect(() => {
    const next = new URLSearchParams();
    if (q) next.set("q", q);
    if (filters.role) next.set("role", filters.role);
    if (filters.status) next.set("status", filters.status);
    if (filters.departmentId) next.set("department", filters.departmentId);
    if (filters.access) next.set("access", filters.access);
    if (filters.page) next.set("page", String(filters.page));
    const query = next.toString();
    if (query !== (params?.toString() ?? "")) {
      router.replace(`${pathname ?? "/settings/access"}${query ? `?${query}` : ""}`, { scroll: false });
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [q, filters]);

  const load = useCallback(async () => {
    const id = ++requestId.current;
    setLoading(true);
    setError("");
    try {
      const page = await authenticatedFetch((s) => searchAccessStaff(s, {
        q, role: filters.role, status: filters.status, departmentId: filters.departmentId, access: filters.access,
        page: filters.page, size: PAGE_SIZE,
      }));
      if (id === requestId.current) setData(page); // an older, slower answer never replaces a newer one
    } catch (err) {
      if (id === requestId.current) setError(err instanceof Error ? err.message : "Could not load staff");
    } finally {
      if (id === requestId.current) setLoading(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [q, filters]);

  useEffect(() => { void load(); }, [load]);

  const loadGrants = useCallback(async () => {
    setGrantsError("");
    try {
      setGrants(await authenticatedFetch(getSettingsAccess));
    } catch (err) {
      setGrantsError(err instanceof Error ? err.message : "Could not load access");
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  useEffect(() => { void loadGrants(); }, [loadGrants]);

  // a new search goes back to the first page
  const firstSearch = useRef(true);
  useEffect(() => {
    if (firstSearch.current) {
      firstSearch.current = false;
      return;
    }
    setFilters((f) => (f.page === 0 ? f : { ...f, page: 0 }));
  }, [q]);

  const set = (patch: Partial<Filters>) => setFilters((f) => ({ ...f, ...patch, page: patch.page ?? 0 }));
  const filtered = Boolean(search.trim() || filters.role || filters.status || filters.departmentId || filters.access);
  const clearAll = () => {
    setSearch("");
    setFilters({ role: "", status: "", departmentId: "", access: "", page: 0 });
  };

  return (
    <div className="grid gap-5">
      <Panel title="Who can change settings" description="Administrators can see and change everything. Managers can view General, Orders, Tables, Loyalty and Inventory. Give other staff exactly the sections they need here.">
        {grantsError ? <ErrorState message={grantsError} onRetry={() => void loadGrants()} /> : !grants ? <Skeleton className="h-10" /> : grants.users.length ? (
          <ul className="grid gap-1 text-sm">
            {grants.users.map((u) => (
              <li key={u.userId}><span className="font-semibold">{u.name}</span> ({u.role.toLowerCase()}): {u.permissions.map((p) => p.replace("settings.", "")).join(", ")}</li>
            ))}
          </ul>
        ) : <p className="text-sm text-ink-muted">No extra access has been granted.</p>}
      </Panel>

      <Panel title="Staff" description="Search by name, employee number, e-mail or phone number (the e-mail and phone are what staff sign in with).">
        <div className="grid gap-3">
          <div className="flex flex-col gap-2 sm:flex-row sm:items-center">
            <div className="flex-1 [&>label]:block">
              <SearchBox value={search} onChange={setSearch} placeholder="Search staff by name, employee ID, e-mail or phone" />
            </div>
            {filtered ? (
              <button type="button" className="btn btn-ghost btn-sm self-start sm:self-auto" onClick={clearAll}>
                <Icon name="close" size={16} /> Clear search
              </button>
            ) : null}
          </div>
          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <SelectField label="Role" value={filters.role} onChange={(role) => set({ role })}
              options={[{ value: "", label: "All roles" }, ...(data?.roles ?? [])]} />
            <SelectField label="Account" value={filters.status} onChange={(status) => set({ status: status as Filters["status"] })}
              options={[{ value: "", label: "Any status" }, { value: "ACTIVE", label: "Active" }, { value: "INACTIVE", label: "Deactivated" }]} />
            <SelectField label="Department" value={filters.departmentId} onChange={(departmentId) => set({ departmentId })}
              options={[{ value: "", label: "All departments" }, ...(data?.departments ?? [])]} />
            <SelectField label="Settings access" value={filters.access} onChange={(access) => set({ access: access as Filters["access"] })}
              options={[{ value: "", label: "Anyone" }, { value: "GRANTED", label: "Has access" }, { value: "NONE", label: "No access" }]} />
          </div>
        </div>

        {error ? <ErrorState message={error} onRetry={() => void load()} /> : !data ? <Skeleton className="h-48" /> : data.items.length === 0 ? (
          <EmptyState compact icon="search"
            title={filtered ? "No staff match your search" : "No staff yet"}
            description={filtered ? "Try another name, number or filter." : "Staff accounts appear here once they are created."}
            action={filtered ? <button type="button" className="btn btn-secondary btn-sm" onClick={clearAll}>Clear search</button> : undefined} />
        ) : (
          <div className={`grid gap-2 ${loading ? "opacity-60" : ""}`} aria-busy={loading || undefined}>
            <p className="sr-only" role="status">{data.total} staff found</p>
            <ul className="divide-y divide-line rounded-xl border border-line">
              {data.items.map((row) => (
                <li key={row.userId} className="flex flex-col gap-2 p-3 sm:flex-row sm:items-center sm:justify-between">
                  <div className="min-w-0">
                    <p className="flex flex-wrap items-center gap-2 font-semibold">
                      {row.name}
                      <span className="badge badge-neutral">{row.role.charAt(0) + row.role.slice(1).toLowerCase()}</span>
                      {!row.active ? <span className="badge badge-danger">Deactivated</span> : null}
                    </p>
                    <p className="truncate text-sm text-ink-muted">
                      {[row.employeeNumber, row.departmentName, row.email, row.phone].filter(Boolean).join(" · ")}
                    </p>
                    <p className="text-xs text-ink-soft">
                      {row.permissions.length ? `Settings: ${row.permissions.map((p) => p.replace("settings.", "")).join(", ")}` : "No settings access"}
                    </p>
                  </div>
                  <button type="button" className="btn btn-secondary btn-sm shrink-0" onClick={() => setEditing(row)}
                    aria-label={`Change settings access for ${row.name}`}>
                    <Icon name="shield" size={16} /> Change access
                  </button>
                </li>
              ))}
            </ul>
            <Pager page={data.page} size={data.size} total={data.total} onPage={(page) => set({ page })} />
          </div>
        )}
      </Panel>

      {editing && grants ? (
        <AccessEditor key={editing.userId} row={editing} grantable={grants.grantable}
          onClose={() => setEditing(null)}
          onSaved={(permissions) => {
            setGrants((g) => g ? {
              ...g,
              users: [...g.users.filter((u) => u.userId !== editing.userId), { userId: editing.userId, name: editing.name, role: editing.role, permissions }]
                .filter((u) => u.permissions.length > 0)
                .sort((a, b) => a.name.localeCompare(b.name)),
            } : g);
            setData((d) => d ? { ...d, items: d.items.map((r) => r.userId === editing.userId ? { ...r, permissions } : r) } : d);
            setEditing((e) => e ? { ...e, permissions } : e);
          }} />
      ) : null}
    </div>
  );
}

function AccessEditor({ row, grantable, onClose, onSaved }: {
  row: AccessStaffRow;
  grantable: string[];
  onClose: () => void;
  onSaved: (permissions: string[]) => void;
}) {
  const { authenticatedFetch } = useStaffSession();
  const [selected, setSelected] = useState<string[]>(row.permissions);
  const [busy, setBusy] = useState(false);
  const [saved, setSaved] = useState("");
  const [error, setError] = useState("");
  const sections = useMemo(() => [...new Set(grantable.map((p) => p.split(".")[1]))], [grantable]);
  const level = (section: string) => selected.includes(`settings.${section}.manage`) ? "manage" : selected.includes(`settings.${section}.view`) ? "view" : "none";
  const setLevel = (section: string, value: string) => {
    const rest = selected.filter((p) => p.split(".")[1] !== section);
    setSelected(value === "none" ? rest : [...rest, `settings.${section}.${value}`]);
    setSaved("");
  };

  async function save() {
    if (busy) return;
    setBusy(true);
    setError("");
    try {
      const result = await authenticatedFetch((s) => setSettingsAccess(s, row.userId, selected));
      onSaved(result.permissions);
      setSaved(`Saved for ${result.name}.`);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not save");
    } finally {
      setBusy(false);
    }
  }

  return (
    <Panel title={`Change access: ${row.name}`} description={`${row.role.charAt(0) + row.role.slice(1).toLowerCase()}${row.active ? "" : " · deactivated account"}`}>
      <div className="grid gap-3 sm:grid-cols-2">
        {sections.map((section) => (
          <SelectField key={section} label={section.charAt(0).toUpperCase() + section.slice(1)} value={level(section)}
            onChange={(value) => setLevel(section, value)}
            options={[{ value: "none", label: "No access" }, { value: "view", label: "View" }, { value: "manage", label: "View and change" }]} />
        ))}
      </div>
      {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
      <div className="flex flex-wrap items-center justify-end gap-3">
        {saved ? <span className="text-sm font-semibold text-success-on" role="status">{saved}</span> : null}
        <button type="button" className="btn btn-ghost btn-md" onClick={onClose}>Close</button>
        <button type="button" className="btn btn-primary btn-md" disabled={busy} onClick={() => void save()}>{busy ? <Spinner /> : null} Save access</button>
      </div>
    </Panel>
  );
}
