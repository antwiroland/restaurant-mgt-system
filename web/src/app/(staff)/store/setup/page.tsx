"use client";

import { useCallback, useEffect, useState } from "react";
import { Drawer } from "@/components/Drawer";
import { Icon } from "@/components/Icon";
import { EmptyState, ErrorState, PageHeader } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { useStoreAccess } from "@/features/store/StoreAccessContext";
import { Field, StoreGuard, StoreTabs, TableSkeleton, errorMessage } from "@/features/store/ui";
import { getBranches, type BranchRecord } from "@/lib/apiClient";
import {
  getCategories, getDepartments, getGrants, getPermissionCatalogue, getSettings, getStaff, getStores, getUnits, saveCategory, saveGrants,
  saveSettings, saveStore, saveUnit,
  type Category, type DepartmentOption, type PermissionCatalogue, type Settings, type StaffOption, type Store, type StoreInput, type StoreType,
  type Unit, type UserGrants,
} from "@/lib/storeApi";

type Tab = "stores" | "categories" | "units" | "settings" | "access";

export default function StoreSetupPage() {
  return (
    <StoreGuard anyOf={["store.settings.manage"]} title="Store setup is for administrators">
      <Setup />
    </StoreGuard>
  );
}

function Setup() {
  const { access } = useStoreAccess();
  const [tab, setTab] = useState<Tab>("stores");
  const tabs: { key: Tab; label: string; show: boolean }[] = [
    { key: "stores", label: "Stores", show: true },
    { key: "categories", label: "Categories", show: true },
    { key: "units", label: "Units", show: true },
    { key: "settings", label: "Rules", show: true },
    { key: "access", label: "Permissions", show: access?.role === "ADMIN" },
  ];
  return (
    <div className="grid gap-6">
      <PageHeader eyebrow="Store & Inventory" title="Store setup" icon="settings" description="Store locations, item categories and units, approval rules and who may do what." />
      <StoreTabs />
      <div className="segmented flex-wrap" role="tablist">
        {tabs.filter((t) => t.show).map((t) => <button key={t.key} type="button" role="tab" aria-selected={tab === t.key} onClick={() => setTab(t.key)}>{t.label}</button>)}
      </div>
      {tab === "stores" ? <Stores /> : null}
      {tab === "categories" ? <Categories /> : null}
      {tab === "units" ? <Units /> : null}
      {tab === "settings" ? <Rules /> : null}
      {tab === "access" ? <Access /> : null}
    </div>
  );
}

// ---------------------------------------------------------------------------------------------- stores

function Stores() {
  const { authenticatedFetch } = useStaffSession();
  const [stores, setStores] = useState<Store[] | null>(null);
  const [branches, setBranches] = useState<BranchRecord[]>([]);
  const [error, setError] = useState("");
  const [editing, setEditing] = useState<Store | "new" | null>(null);

  const load = useCallback(async () => {
    setError("");
    try {
      setStores(await authenticatedFetch((s) => getStores(s, { includeInactive: true })));
    } catch (err) {
      setError(errorMessage(err, "Could not load stores"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    void load();
    void authenticatedFetch((s) => getBranches(s)).then(setBranches).catch(() => setBranches([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [load]);

  return (
    <section className="panel grid gap-4">
      <div className="flex justify-end"><button type="button" className="btn btn-primary btn-sm" onClick={() => setEditing("new")}><Icon name="plus" size={14} /> New store</button></div>
      {error ? <ErrorState message={error} onRetry={load} /> : !stores ? <TableSkeleton /> : stores.length === 0 ? (
        <EmptyState icon="store" title="No stores yet" description="Create a central store for each branch, and departmental stores if departments keep their own stock." />
      ) : (
        <table className="data-table">
          <thead><tr><th>Store</th><th>Branch</th><th>Type</th><th>Storekeeper</th><th>Serves</th><th className="text-right">Items held</th><th>Status</th></tr></thead>
          <tbody>
            {stores.map((s) => (
              <tr key={s.id}>
                <td><button type="button" className="text-left font-semibold hover:text-brand" onClick={() => setEditing(s)}>{s.name}</button><p className="text-xs text-ink-muted tabular">{s.code}</p></td>
                <td>{s.branchName ?? "—"}</td>
                <td>{s.storeType === "CENTRAL" ? "Central" : `Departmental${s.parentStoreName ? ` (under ${s.parentStoreName})` : ""}`}</td>
                <td>{s.keeperName ?? "—"}{s.managerName ? <p className="text-xs text-ink-muted">Manager: {s.managerName}</p> : null}</td>
                <td>{s.departments.length ? s.departments.map((d) => d.name).join(", ") : "All departments"}</td>
                <td className="text-right tabular">{s.itemsInStock}</td>
                <td><span className={`badge ${s.active ? "badge-success" : "badge-neutral"}`}>{s.active ? "Open" : "Closed"}</span></td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      <StoreForm open={editing !== null} store={editing === "new" ? null : editing} stores={stores ?? []} branches={branches}
        onClose={() => setEditing(null)} onSaved={() => { setEditing(null); void load(); }} />
    </section>
  );
}

function StoreForm({ open, store, stores, branches, onClose, onSaved }: {
  open: boolean; store: Store | null; stores: Store[]; branches: BranchRecord[]; onClose: () => void; onSaved: () => void;
}) {
  const { authenticatedFetch } = useStaffSession();
  const [draft, setDraft] = useState<StoreInput>({ code: "", name: "", storeType: "CENTRAL", departmentIds: [] });
  const [staff, setStaff] = useState<StaffOption[]>([]);
  const [departments, setDepartments] = useState<DepartmentOption[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!open) return;
    setError("");
    setDraft(store ? {
      code: store.code, name: store.name, branchId: store.branchId, storeType: store.storeType, parentStoreId: store.parentStoreId,
      description: store.description, managerUserId: store.managerUserId, keeperUserId: store.keeperUserId, storageLocation: store.storageLocation,
      departmentIds: store.departments.map((d) => d.id), active: store.active, version: store.version,
    } : { code: "", name: "", storeType: "CENTRAL", departmentIds: [], branchId: branches[0]?.id ?? null, active: true });
  }, [open, store, branches]);

  useEffect(() => {
    if (!open) return;
    const branchId = draft.branchId ?? undefined;
    void authenticatedFetch((s) => getStaff(s, { branchId })).then(setStaff).catch(() => setStaff([]));
    void authenticatedFetch((s) => getDepartments(s, branchId)).then(setDepartments).catch(() => setDepartments([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, draft.branchId]);

  const up = (patch: Partial<StoreInput>) => setDraft((d) => ({ ...d, ...patch }));
  const toggleDept = (id: string) => up({ departmentIds: draft.departmentIds.includes(id) ? draft.departmentIds.filter((x) => x !== id) : [...draft.departmentIds, id] });

  async function save() {
    setBusy(true);
    setError("");
    try {
      await authenticatedFetch((s) => saveStore(s, store?.id ?? null, draft));
      onSaved();
    } catch (err) {
      setError(errorMessage(err, "Could not save the store"));
    } finally {
      setBusy(false);
    }
  }

  const sameBranchStaff = staff.filter((p) => !draft.branchId || p.branchId === draft.branchId || p.branchId === null);
  return (
    <Drawer open={open} title={store ? `Edit ${store.name}` : "New store"} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-md" onClick={onClose} disabled={busy}>Cancel</button>
          <button type="button" className="btn btn-primary btn-md" onClick={() => void save()} disabled={busy || !draft.code || !draft.name}>{busy ? "Saving…" : "Save store"}</button>
        </>
      )}>
      <div className="grid gap-4">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="Code"><input className="input" value={draft.code} onChange={(e) => up({ code: e.target.value.toUpperCase() })} maxLength={20} /></Field>
          <Field label="Name"><input className="input" value={draft.name} onChange={(e) => up({ name: e.target.value })} maxLength={120} /></Field>
          <Field label="Branch">
            <select className="select" value={draft.branchId ?? ""} onChange={(e) => up({ branchId: e.target.value || null, parentStoreId: null, departmentIds: [], keeperUserId: null, managerUserId: null })}>
              {branches.length === 0 ? <option value="">No branches</option> : null}
              {branches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
            </select>
          </Field>
          <Field label="Type">
            <select className="select" value={draft.storeType} onChange={(e) => up({ storeType: e.target.value as StoreType })}>
              <option value="CENTRAL">Central store</option>
              <option value="DEPARTMENTAL">Departmental store</option>
            </select>
          </Field>
          {draft.storeType === "DEPARTMENTAL" ? (
            <Field label="Supplied by (central store)">
              <select className="select" value={draft.parentStoreId ?? ""} onChange={(e) => up({ parentStoreId: e.target.value || null })}>
                <option value="">None</option>
                {stores.filter((s) => s.storeType === "CENTRAL" && s.branchId === draft.branchId && s.id !== store?.id).map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
              </select>
            </Field>
          ) : null}
          <Field label="Storekeeper">
            <select className="select" value={draft.keeperUserId ?? ""} onChange={(e) => up({ keeperUserId: e.target.value || null })}>
              <option value="">None</option>
              {sameBranchStaff.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
            </select>
          </Field>
          <Field label="Store manager">
            <select className="select" value={draft.managerUserId ?? ""} onChange={(e) => up({ managerUserId: e.target.value || null })}>
              <option value="">None</option>
              {sameBranchStaff.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
            </select>
          </Field>
          <Field label="Storage location"><input className="input" value={draft.storageLocation ?? ""} onChange={(e) => up({ storageLocation: e.target.value })} maxLength={160} /></Field>
        </div>
        <fieldset className="grid gap-2 rounded-lg border border-line p-3">
          <legend className="px-1 text-sm font-semibold">Departments served</legend>
          <p className="text-xs text-ink-muted">{draft.storeType === "DEPARTMENTAL" ? "Choose at least one." : "Leave all unticked to serve every department."}</p>
          <div className="grid gap-1 sm:grid-cols-2">
            {departments.map((d) => (
              <label key={d.id} className="flex items-center gap-2 text-sm"><input type="checkbox" checked={draft.departmentIds.includes(d.id)} onChange={() => toggleDept(d.id)} /> {d.name}</label>
            ))}
          </div>
          {departments.length === 0 ? <p className="text-sm text-ink-muted">No departments in this branch. Create them under HR → Departments.</p> : null}
        </fieldset>
        <Field label="Description"><textarea className="input" rows={2} value={draft.description ?? ""} onChange={(e) => up({ description: e.target.value })} maxLength={500} /></Field>
        {store ? <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={draft.active !== false} onChange={(e) => up({ active: e.target.checked })} /> Open (a store holding stock or with open requisitions cannot be closed)</label> : null}
      </div>
    </Drawer>
  );
}

// ---------------------------------------------------------------------------------------------- categories & units

function Categories() {
  const { authenticatedFetch } = useStaffSession();
  const [rows, setRows] = useState<Category[] | null>(null);
  const [error, setError] = useState("");
  const [draft, setDraft] = useState<{ id: string | null; code: string; name: string; parentId: string; active: boolean } | null>(null);
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    setError("");
    try {
      setRows(await authenticatedFetch((s) => getCategories(s)));
    } catch (err) {
      setError(errorMessage(err, "Could not load categories"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  useEffect(() => { void load(); }, [load]);

  async function save() {
    if (!draft) return;
    setBusy(true);
    setError("");
    try {
      await authenticatedFetch((s) => saveCategory(s, draft.id, { code: draft.code, name: draft.name, parentId: draft.parentId || null, active: draft.active }));
      setDraft(null);
      await load();
    } catch (err) {
      setError(errorMessage(err, "Could not save the category"));
    } finally {
      setBusy(false);
    }
  }

  const top = (rows ?? []).filter((c) => !c.parentId);
  return (
    <section className="panel grid gap-4">
      {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
      {draft ? (
        <div className="grid gap-3 rounded-lg border border-line p-3 sm:grid-cols-[8rem_1fr_1fr_auto_auto] sm:items-end">
          <Field label="Code"><input className="input" value={draft.code} onChange={(e) => setDraft({ ...draft, code: e.target.value.toUpperCase() })} maxLength={30} /></Field>
          <Field label="Name"><input className="input" value={draft.name} onChange={(e) => setDraft({ ...draft, name: e.target.value })} maxLength={80} /></Field>
          <Field label="Parent (for a subcategory)">
            <select className="select" value={draft.parentId} onChange={(e) => setDraft({ ...draft, parentId: e.target.value })}>
              <option value="">None (top level)</option>
              {top.filter((c) => c.id !== draft.id).map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
            </select>
          </Field>
          <label className="flex items-center gap-2 pb-2 text-sm"><input type="checkbox" checked={draft.active} onChange={(e) => setDraft({ ...draft, active: e.target.checked })} /> Active</label>
          <div className="flex gap-2 pb-0.5">
            <button type="button" className="btn btn-secondary btn-sm" onClick={() => setDraft(null)}>Cancel</button>
            <button type="button" className="btn btn-primary btn-sm" onClick={() => void save()} disabled={busy || !draft.code || !draft.name}>Save</button>
          </div>
        </div>
      ) : (
        <div className="flex justify-end"><button type="button" className="btn btn-primary btn-sm" onClick={() => setDraft({ id: null, code: "", name: "", parentId: "", active: true })}><Icon name="plus" size={14} /> New category</button></div>
      )}
      {!rows ? <TableSkeleton /> : (
        <table className="data-table">
          <thead><tr><th>Category</th><th>Code</th><th>Status</th></tr></thead>
          <tbody>
            {top.flatMap((c) => [c, ...rows.filter((x) => x.parentId === c.id)]).map((c) => (
              <tr key={c.id}>
                <td className={c.parentId ? "pl-8" : "font-semibold"}>
                  <button type="button" className="text-left hover:text-brand" onClick={() => setDraft({ id: c.id, code: c.code, name: c.name, parentId: c.parentId ?? "", active: c.active })}>{c.name}</button>
                </td>
                <td className="tabular">{c.code}</td>
                <td><span className={`badge ${c.active ? "badge-success" : "badge-neutral"}`}>{c.active ? "Active" : "Inactive"}</span></td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}

function Units() {
  const { authenticatedFetch } = useStaffSession();
  const [rows, setRows] = useState<Unit[] | null>(null);
  const [error, setError] = useState("");
  const [draft, setDraft] = useState<{ id: string | null; code: string; name: string; allowsDecimal: boolean; active: boolean } | null>(null);
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    setError("");
    try {
      setRows(await authenticatedFetch((s) => getUnits(s)));
    } catch (err) {
      setError(errorMessage(err, "Could not load units"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  useEffect(() => { void load(); }, [load]);

  async function save() {
    if (!draft) return;
    setBusy(true);
    setError("");
    try {
      await authenticatedFetch((s) => saveUnit(s, draft.id, { code: draft.code, name: draft.name, allowsDecimal: draft.allowsDecimal, active: draft.active }));
      setDraft(null);
      await load();
    } catch (err) {
      setError(errorMessage(err, "Could not save the unit"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="panel grid gap-4">
      {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
      {draft ? (
        <div className="grid gap-3 rounded-lg border border-line p-3 sm:grid-cols-[8rem_1fr_auto_auto_auto] sm:items-end">
          <Field label="Code"><input className="input" value={draft.code} onChange={(e) => setDraft({ ...draft, code: e.target.value.toUpperCase() })} maxLength={12} /></Field>
          <Field label="Name"><input className="input" value={draft.name} onChange={(e) => setDraft({ ...draft, name: e.target.value })} maxLength={60} /></Field>
          <label className="flex items-center gap-2 pb-2 text-sm"><input type="checkbox" checked={draft.allowsDecimal} onChange={(e) => setDraft({ ...draft, allowsDecimal: e.target.checked })} /> Allows fractions</label>
          <label className="flex items-center gap-2 pb-2 text-sm"><input type="checkbox" checked={draft.active} onChange={(e) => setDraft({ ...draft, active: e.target.checked })} /> Active</label>
          <div className="flex gap-2 pb-0.5">
            <button type="button" className="btn btn-secondary btn-sm" onClick={() => setDraft(null)}>Cancel</button>
            <button type="button" className="btn btn-primary btn-sm" onClick={() => void save()} disabled={busy || !draft.code || !draft.name}>Save</button>
          </div>
        </div>
      ) : (
        <div className="flex justify-end"><button type="button" className="btn btn-primary btn-sm" onClick={() => setDraft({ id: null, code: "", name: "", allowsDecimal: false, active: true })}><Icon name="plus" size={14} /> New unit</button></div>
      )}
      {!rows ? <TableSkeleton /> : (
        <table className="data-table">
          <thead><tr><th>Unit</th><th>Code</th><th>Quantities</th><th>Status</th></tr></thead>
          <tbody>
            {rows.map((u) => (
              <tr key={u.id}>
                <td><button type="button" className="text-left font-semibold hover:text-brand" onClick={() => setDraft({ id: u.id, code: u.code, name: u.name, allowsDecimal: u.allowsDecimal, active: u.active })}>{u.name}</button></td>
                <td className="tabular">{u.code}</td>
                <td>{u.allowsDecimal ? "Fractions allowed" : "Whole numbers"}</td>
                <td><span className={`badge ${u.active ? "badge-success" : "badge-neutral"}`}>{u.active ? "Active" : "Inactive"}</span></td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}

// ---------------------------------------------------------------------------------------------- rules

function Rules() {
  const { authenticatedFetch } = useStaffSession();
  const [settings, setSettings] = useState<Settings | null>(null);
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    void authenticatedFetch((s) => getSettings(s)).then(setSettings).catch((err) => setError(errorMessage(err, "Could not load settings")));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function save() {
    if (!settings) return;
    setBusy(true);
    setError("");
    setSaved(false);
    try {
      setSettings(await authenticatedFetch((s) => saveSettings(s, {
        requireDepartmentEndorsement: settings.requireDepartmentEndorsement, allowSelfApproval: settings.allowSelfApproval,
        defaultReturnDays: settings.defaultReturnDays, expiryWarningDays: settings.expiryWarningDays,
      })));
      setSaved(true);
    } catch (err) {
      setError(errorMessage(err, "Could not save settings"));
    } finally {
      setBusy(false);
    }
  }

  if (!settings) return error ? <ErrorState message={error} /> : <TableSkeleton rows={3} />;
  return (
    <section className="panel grid max-w-2xl gap-4">
      {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
      {saved ? <p className="alert alert-success" role="status">Saved.</p> : null}
      <label className="flex items-start gap-3 text-sm">
        <input type="checkbox" className="mt-1" checked={settings.requireDepartmentEndorsement} onChange={(e) => setSettings({ ...settings, requireDepartmentEndorsement: e.target.checked })} />
        <span><strong>Department manager endorses first.</strong> Submitted requisitions wait for the department manager before going to the store approver.</span>
      </label>
      <label className="flex items-start gap-3 text-sm">
        <input type="checkbox" className="mt-1" checked={settings.allowSelfApproval} onChange={(e) => setSettings({ ...settings, allowSelfApproval: e.target.checked })} />
        <span><strong>Allow approving your own requests.</strong> Off by default: requisitions and write-offs need a second person.</span>
      </label>
      <div className="grid gap-3 sm:grid-cols-2">
        <Field label="Default return period (days)" hint="For returnable items without their own period">
          <input className="input" type="number" min="0" max="365" value={settings.defaultReturnDays} onChange={(e) => setSettings({ ...settings, defaultReturnDays: Number(e.target.value) })} />
        </Field>
        <Field label="Expiry warning (days)" hint="Used once batch and expiry tracking is enabled">
          <input className="input" type="number" min="0" max="365" value={settings.expiryWarningDays} onChange={(e) => setSettings({ ...settings, expiryWarningDays: Number(e.target.value) })} />
        </Field>
      </div>
      <button type="button" className="btn btn-primary btn-md justify-self-start" onClick={() => void save()} disabled={busy}>{busy ? "Saving…" : "Save rules"}</button>
    </section>
  );
}

// ---------------------------------------------------------------------------------------------- access

function Access() {
  const { authenticatedFetch } = useStaffSession();
  const { refresh } = useStoreAccess();
  const [catalogue, setCatalogue] = useState<PermissionCatalogue | null>(null);
  const [grants, setGrants] = useState<UserGrants[] | null>(null);
  const [selected, setSelected] = useState<UserGrants | null>(null);
  const [draft, setDraft] = useState<string[]>([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    setError("");
    try {
      const [c, g] = await Promise.all([authenticatedFetch((s) => getPermissionCatalogue(s)), authenticatedFetch((s) => getGrants(s))]);
      setCatalogue(c);
      setGrants(g);
    } catch (err) {
      setError(errorMessage(err, "Could not load permissions"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  useEffect(() => { void load(); }, [load]);

  async function save() {
    if (!selected) return;
    setBusy(true);
    setError("");
    try {
      const updated = await authenticatedFetch((s) => saveGrants(s, selected.userId, draft));
      setGrants((gs) => gs?.map((g) => (g.userId === updated.userId ? updated : g)) ?? null);
      setSelected(null);
      void refresh();
    } catch (err) {
      setError(errorMessage(err, "Could not save permissions"));
    } finally {
      setBusy(false);
    }
  }

  if (error && !grants) return <ErrorState message={error} onRetry={load} />;
  if (!grants || !catalogue) return <TableSkeleton />;
  return (
    <section className="panel grid gap-4">
      <p className="text-sm text-ink-soft">Role defaults apply automatically (managers run their branch&apos;s stores; other staff can raise requisitions). Grant extra permissions here to make someone a storekeeper, approver or auditor.</p>
      <table className="data-table">
        <thead><tr><th>Staff member</th><th>Role</th><th>Branch</th><th>Extra store permissions</th></tr></thead>
        <tbody>
          {grants.map((g) => (
            <tr key={g.userId}>
              <td><button type="button" className="text-left font-semibold hover:text-brand" onClick={() => { setSelected(g); setDraft(g.grantedPermissions); }}>{g.name}</button></td>
              <td>{g.role}</td>
              <td>{g.branchName ?? "All branches"}</td>
              <td className="text-sm">{g.grantedPermissions.length ? `${g.grantedPermissions.length} granted` : <span className="text-ink-muted">Role defaults only</span>}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <Drawer open={selected !== null} title={selected ? `Store permissions · ${selected.name}` : ""} onClose={() => setSelected(null)}
        footer={(
          <>
            <button type="button" className="btn btn-secondary btn-md" onClick={() => setSelected(null)} disabled={busy}>Cancel</button>
            <button type="button" className="btn btn-primary btn-md" onClick={() => void save()} disabled={busy}>{busy ? "Saving…" : "Save permissions"}</button>
          </>
        )}>
        {selected ? (
          <div className="grid gap-4">
            {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
            <div className="grid gap-2">
              <p className="text-sm font-semibold">Apply a preset</p>
              <div className="flex flex-wrap gap-2">
                {catalogue.presets.map((p) => (
                  <button key={p.name} type="button" className="chip" onClick={() => setDraft(Array.from(new Set([...draft, ...p.permissions])))}>{p.name}</button>
                ))}
                <button type="button" className="chip" onClick={() => setDraft([])}>Clear grants</button>
              </div>
            </div>
            <ul className="grid gap-2">
              {catalogue.permissions.map((p) => {
                const fromRole = selected.rolePermissions.includes(p.code);
                return (
                  <li key={p.code}>
                    <label className="flex items-start gap-2 text-sm">
                      <input type="checkbox" className="mt-1" checked={fromRole || draft.includes(p.code)} disabled={fromRole}
                        onChange={(e) => setDraft(e.target.checked ? [...draft, p.code] : draft.filter((c) => c !== p.code))} />
                      <span>{p.description}<span className="block text-xs text-ink-muted">{p.code}{fromRole ? " · included with the role" : ""}</span></span>
                    </label>
                  </li>
                );
              })}
            </ul>
          </div>
        ) : null}
      </Drawer>
    </section>
  );
}
