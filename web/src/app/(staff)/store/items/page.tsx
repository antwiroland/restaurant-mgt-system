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
  ClassBadge, Detail, Field, Pager, SearchBox, StoreBadge, StoreGuard, StoreTabs, TableSkeleton, errorMessage, formatDateTime, useDebounced,
} from "@/features/store/ui";
import { getIngredients, type IngredientRecord } from "@/lib/apiClient";
import { formatMoney } from "@/lib/brand";
import {
  getCategories, getItem, getItems, getStores, getUnits, qty, recordAdjustment, recordOpening, releaseQuarantine, saveItem,
  type Category, type Classification, type Item, type ItemDetail, type ItemFilters, type ItemInput, type Page, type StockStatus, type Store, type Unit,
} from "@/lib/storeApi";

export default function StoreItemsPage() {
  return (
    <StoreGuard anyOf={["store.view"]}>
      <Suspense fallback={<TableSkeleton />}>
        <ItemsScreen />
      </Suspense>
    </StoreGuard>
  );
}

function ItemsScreen() {
  const { authenticatedFetch } = useStaffSession();
  const { can } = useStoreAccess();
  const params = useSearchParams();
  const [search, setSearch] = useState(params.get("q") ?? "");
  const q = useDebounced(search);
  const [filters, setFilters] = useState<ItemFilters>({ stock: (params.get("stock") as StockStatus) ?? "", page: 0, size: 25 });
  const [data, setData] = useState<Page<Item> | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [units, setUnits] = useState<Unit[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);
  const [stores, setStores] = useState<Store[]>([]);
  const [editing, setEditing] = useState<Item | "new" | null>(null);
  const [viewing, setViewing] = useState<string | null>(null);

  useEffect(() => {
    void (async () => {
      try {
        const [u, c, s] = await Promise.all([
          authenticatedFetch((x) => getUnits(x)), authenticatedFetch((x) => getCategories(x)), authenticatedFetch((x) => getStores(x)),
        ]);
        setUnits(u.filter((x) => x.active));
        setCategories(c.filter((x) => x.active));
        setStores(s);
      } catch (err) {
        setError(errorMessage(err, "Could not load units, categories and stores"));
      }
    })();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      setData(await authenticatedFetch((s) => getItems(s, { ...filters, q })));
    } catch (err) {
      setError(errorMessage(err, "Could not load items"));
    } finally {
      setLoading(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [filters, q]);

  useEffect(() => { void load(); }, [load]);
  const set = (patch: Partial<ItemFilters>) => setFilters((f) => ({ ...f, ...patch, page: patch.page ?? 0 }));
  const topCategories = categories.filter((c) => !c.parentId);

  return (
    <div className="grid gap-6">
      <PageHeader
        eyebrow="Store & Inventory"
        title="Items & stock"
        icon="box"
        description="The store catalogue with live balances. Quantities are in each item's issue unit."
        actions={can("store.item.manage") ? (
          <button type="button" className="btn btn-primary btn-md" onClick={() => setEditing("new")} disabled={!units.length || !categories.length}>
            <Icon name="plus" size={16} /> New item
          </button>
        ) : null}
      />
      <StoreTabs />

      <section className="panel grid gap-4">
        <div className="grid gap-3 md:grid-cols-[minmax(0,2fr)_repeat(4,minmax(0,1fr))]">
          <SearchBox value={search} onChange={setSearch} placeholder="Name, SKU or barcode" />
          <select className="select" aria-label="Store" value={filters.storeId ?? ""} onChange={(e) => set({ storeId: e.target.value || undefined })}>
            <option value="">All my stores</option>
            {stores.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
          </select>
          <select className="select" aria-label="Category" value={filters.categoryId ?? ""} onChange={(e) => set({ categoryId: e.target.value || undefined })}>
            <option value="">All categories</option>
            {topCategories.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
          </select>
          <select className="select" aria-label="Classification" value={filters.classification ?? ""} onChange={(e) => set({ classification: e.target.value as Classification | "" })}>
            <option value="">Returnable and not</option>
            <option value="RETURNABLE">Returnable</option>
            <option value="NON_RETURNABLE">Non-returnable</option>
          </select>
          <select className="select" aria-label="Stock level" value={filters.stock ?? ""} onChange={(e) => set({ stock: e.target.value as StockStatus | "" })}>
            <option value="">Any stock level</option>
            <option value="LOW">Low</option>
            <option value="OUT">Out of stock</option>
            <option value="OK">In stock</option>
          </select>
        </div>
        <label className="flex items-center gap-2 text-sm text-ink-soft">
          <input type="checkbox" checked={filters.active === false} onChange={(e) => set({ active: e.target.checked ? false : "" })} /> Show inactive items only
        </label>

        {error ? <ErrorState message={error} onRetry={load} /> : !data && loading ? <TableSkeleton /> : data && data.items.length === 0 ? (
          <EmptyState icon="box" title={q || filters.categoryId || filters.stock ? "No items match these filters" : "No store items yet"}
            description={can("store.item.manage") ? "Create items, then record each store's opening stock." : undefined} />
        ) : data ? (
          <>
            <div className={`overflow-x-auto ${loading ? "opacity-60" : ""}`}>
              <table className="data-table">
                <thead>
                  <tr><th>Item</th><th>Category</th><th>Type</th><th className="text-right">Available</th><th className="text-right">On loan</th><th className="text-right">Quarantine</th><th className="text-right">Value</th><th>Status</th></tr>
                </thead>
                <tbody>
                  {data.items.map((i) => (
                    <tr key={i.id} className={i.active ? "" : "opacity-60"}>
                      <td>
                        <button type="button" className="text-left font-semibold text-ink hover:text-brand" onClick={() => setViewing(i.id)}>{i.name}</button>
                        <p className="text-xs text-ink-muted tabular">{i.sku}{i.active ? "" : " · inactive"}</p>
                      </td>
                      <td>{i.categoryName}{i.subcategoryName ? <p className="text-xs text-ink-muted">{i.subcategoryName}</p> : null}</td>
                      <td><ClassBadge value={i.classification} /></td>
                      <td className="text-right tabular">{qty(i.available)} {i.baseUnit.code}</td>
                      <td className="text-right tabular">{qty(i.onLoan)}</td>
                      <td className="text-right tabular">{qty(i.quarantine)}</td>
                      <td className="text-right tabular">{i.value === null ? "—" : formatMoney(i.value)}</td>
                      <td><StoreBadge status={i.stockStatus} /></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <Pager page={data.page} size={data.size} total={data.total} onPage={(page) => set({ page })} />
          </>
        ) : null}
      </section>

      <ItemForm open={editing !== null} item={editing === "new" ? null : editing} units={units} categories={categories}
        onClose={() => setEditing(null)} onSaved={(d) => { setEditing(null); setViewing(d.item.id); void load(); }} />
      <ItemDrawer itemId={viewing} stores={stores} units={units} onClose={() => setViewing(null)}
        onEdit={(item) => { setViewing(null); setEditing(item); }} onChanged={() => void load()} />
    </div>
  );
}

// ---------------------------------------------------------------------------------------------- item form

type Draft = {
  sku: string; barcode: string; name: string; description: string; categoryId: string; subcategoryId: string; baseUnitId: string;
  purchaseUnitId: string; units: { unitId: string; factor: string }[]; costPrice: string; minLevel: string; maxLevel: string;
  reorderLevel: string; preferredSupplier: string; storageLocation: string; classification: Classification; defaultReturnDays: string; active: boolean;
  ingredientId: string; ingredientFactor: string;
};

function draftFrom(item: Item | null, units: Unit[], categories: Category[]): Draft {
  const n = (v: number | null | undefined) => (v === null || v === undefined ? "" : String(v));
  return {
    sku: item?.sku ?? "", barcode: item?.barcode ?? "", name: item?.name ?? "", description: item?.description ?? "",
    categoryId: item?.categoryId ?? categories.find((c) => !c.parentId)?.id ?? "", subcategoryId: item?.subcategoryId ?? "",
    baseUnitId: item?.baseUnit.id ?? units[0]?.id ?? "", purchaseUnitId: item?.purchaseUnit?.id ?? "",
    units: item?.conversions.filter((c) => c.unitId !== item.baseUnit.id).map((c) => ({ unitId: c.unitId, factor: String(c.factor) })) ?? [],
    costPrice: n(item?.costPrice), minLevel: n(item?.minLevel), maxLevel: n(item?.maxLevel), reorderLevel: n(item?.reorderLevel),
    preferredSupplier: item?.preferredSupplier ?? "", storageLocation: item?.storageLocation ?? "",
    classification: item?.classification ?? "NON_RETURNABLE", defaultReturnDays: n(item?.defaultReturnDays), active: item?.active ?? true,
    ingredientId: item?.ingredientId ?? "", ingredientFactor: item?.ingredientId ? String(item.ingredientFactor) : "1",
  };
}

function ItemForm({ open, item, units, categories, onClose, onSaved }: {
  open: boolean; item: Item | null; units: Unit[]; categories: Category[]; onClose: () => void; onSaved: (d: ItemDetail) => void;
}) {
  const { authenticatedFetch } = useStaffSession();
  const [draft, setDraft] = useState<Draft>(() => draftFrom(item, units, categories));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [ingredients, setIngredients] = useState<IngredientRecord[] | null>(null);

  useEffect(() => {
    if (open) {
      setDraft(draftFrom(item, units, categories));
      setError("");
    }
  }, [open, item, units, categories]);

  useEffect(() => {
    if (!open || ingredients) return;
    // Kitchen ingredients are only listed to admins, managers and cashiers; others simply see no picker.
    void authenticatedFetch((s) => getIngredients(s)).then(setIngredients).catch(() => setIngredients([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open]);

  const up = (patch: Partial<Draft>) => setDraft((d) => ({ ...d, ...patch }));
  const num = (v: string) => (v.trim() === "" ? null : Number(v));
  const baseUnit = units.find((u) => u.id === draft.baseUnitId);

  async function save() {
    setSaving(true);
    setError("");
    try {
      const body: ItemInput = {
        sku: draft.sku, barcode: draft.barcode || null, name: draft.name, description: draft.description || null,
        categoryId: draft.categoryId, subcategoryId: draft.subcategoryId || null, baseUnitId: draft.baseUnitId,
        purchaseUnitId: draft.purchaseUnitId || null,
        units: draft.units.filter((u) => u.unitId && u.factor).map((u) => ({ unitId: u.unitId, factor: Number(u.factor) })),
        costPrice: num(draft.costPrice), minLevel: num(draft.minLevel), maxLevel: num(draft.maxLevel), reorderLevel: num(draft.reorderLevel),
        preferredSupplier: draft.preferredSupplier || null, storageLocation: draft.storageLocation || null,
        classification: draft.classification, defaultReturnDays: num(draft.defaultReturnDays), active: draft.active, version: item?.version,
        ingredientId: draft.classification === "NON_RETURNABLE" && draft.ingredientId ? draft.ingredientId : null,
        ingredientFactor: draft.classification === "NON_RETURNABLE" && draft.ingredientId ? num(draft.ingredientFactor) : null,
      };
      onSaved(await authenticatedFetch((s) => saveItem(s, item?.id ?? null, body)));
    } catch (err) {
      setError(errorMessage(err, "Could not save the item"));
    } finally {
      setSaving(false);
    }
  }

  return (
    <Drawer open={open} title={item ? `Edit ${item.name}` : "New store item"} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-md" onClick={onClose} disabled={saving}>Cancel</button>
          <button type="button" className="btn btn-primary btn-md" onClick={() => void save()} disabled={saving || !draft.sku || !draft.name}>
            {saving ? "Saving…" : "Save item"}
          </button>
        </>
      )}>
      <div className="grid gap-4">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="SKU / item code"><input className="input" value={draft.sku} onChange={(e) => up({ sku: e.target.value.toUpperCase() })} maxLength={40} /></Field>
          <Field label="Barcode" hint="Optional"><input className="input" value={draft.barcode} onChange={(e) => up({ barcode: e.target.value })} maxLength={64} /></Field>
        </div>
        <Field label="Name"><input className="input" value={draft.name} onChange={(e) => up({ name: e.target.value })} maxLength={160} /></Field>
        <Field label="Description"><textarea className="input" rows={2} value={draft.description} onChange={(e) => up({ description: e.target.value })} /></Field>
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="Category">
            <select className="select" value={draft.categoryId} onChange={(e) => up({ categoryId: e.target.value, subcategoryId: "" })}>
              {categories.filter((c) => !c.parentId).map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
            </select>
          </Field>
          <Field label="Subcategory">
            <select className="select" value={draft.subcategoryId} onChange={(e) => up({ subcategoryId: e.target.value })}>
              <option value="">None</option>
              {categories.filter((c) => c.parentId === draft.categoryId).map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
            </select>
          </Field>
        </div>

        <fieldset className="grid gap-3 rounded-lg border border-line p-3">
          <legend className="px-1 text-sm font-semibold">Units</legend>
          <div className="grid gap-3 sm:grid-cols-2">
            <Field label="Issue (base) unit" hint="Stock is counted, requested and issued in this unit">
              <select className="select" value={draft.baseUnitId} onChange={(e) => up({ baseUnitId: e.target.value })}>
                {units.map((u) => <option key={u.id} value={u.id}>{u.name} ({u.code})</option>)}
              </select>
            </Field>
            <Field label="Purchase unit" hint="Must have a conversion below">
              <select className="select" value={draft.purchaseUnitId} onChange={(e) => up({ purchaseUnitId: e.target.value })}>
                <option value="">Same as issue unit</option>
                {units.filter((u) => u.id !== draft.baseUnitId).map((u) => <option key={u.id} value={u.id}>{u.name} ({u.code})</option>)}
              </select>
            </Field>
          </div>
          {draft.units.map((u, i) => (
            <div key={i} className="grid grid-cols-[1fr_auto_8rem_auto] items-end gap-2">
              <Field label="1 ×">
                <select className="select" value={u.unitId} onChange={(e) => up({ units: draft.units.map((x, j) => (j === i ? { ...x, unitId: e.target.value } : x)) })}>
                  <option value="">Choose unit</option>
                  {units.filter((x) => x.id !== draft.baseUnitId).map((x) => <option key={x.id} value={x.id}>{x.name}</option>)}
                </select>
              </Field>
              <span className="pb-2 text-sm text-ink-soft">=</span>
              <Field label={baseUnit?.code ?? "base"}>
                <input className="input" type="number" min="0" step="any" value={u.factor} onChange={(e) => up({ units: draft.units.map((x, j) => (j === i ? { ...x, factor: e.target.value } : x)) })} />
              </Field>
              <button type="button" className="btn btn-ghost btn-sm mb-1" aria-label="Remove conversion" onClick={() => up({ units: draft.units.filter((_, j) => j !== i) })}><Icon name="trash" size={16} /></button>
            </div>
          ))}
          <button type="button" className="btn btn-secondary btn-sm justify-self-start" onClick={() => up({ units: [...draft.units, { unitId: "", factor: "" }] })}>
            <Icon name="plus" size={14} /> Add conversion
          </button>
        </fieldset>

        {draft.classification === "NON_RETURNABLE" && ingredients && ingredients.length > 0 ? (
          <fieldset className="grid gap-3 rounded-lg border border-line p-3">
            <legend className="px-1 text-sm font-semibold">Kitchen supply</legend>
            <p className="text-xs text-ink-muted">
              Link a kitchen ingredient when this item is used in recipes. Signed waybills then add it to that branch&apos;s kitchen
              stock at this item&apos;s cost, and the kitchen stops restocking it directly.
            </p>
            <div className="grid gap-3 sm:grid-cols-2">
              <Field label="Kitchen ingredient">
                <select className="select" value={draft.ingredientId} onChange={(e) => up({ ingredientId: e.target.value })}>
                  <option value="">Not used in recipes</option>
                  {ingredients.map((i) => (
                    <option key={i.id} value={i.id} disabled={!!i.suppliedBy && i.suppliedBy.storeItemId !== item?.id}>
                      {i.name} ({i.unit}){i.suppliedBy && i.suppliedBy.storeItemId !== item?.id ? ` · supplied by ${i.suppliedBy.sku}` : ""}
                    </option>
                  ))}
                </select>
              </Field>
              {draft.ingredientId ? (
                <Field label={`${ingredients.find((i) => i.id === draft.ingredientId)?.unit ?? "Units"} per ${baseUnit?.code ?? "unit"}`}
                  hint={`How much kitchen stock one ${baseUnit?.name.toLowerCase() ?? "unit"} makes`}>
                  <input className="input" type="number" min="0" step="any" value={draft.ingredientFactor} onChange={(e) => up({ ingredientFactor: e.target.value })} />
                </Field>
              ) : null}
            </div>
          </fieldset>
        ) : null}

        <fieldset className="grid gap-3 rounded-lg border border-line p-3">
          <legend className="px-1 text-sm font-semibold">Issuing</legend>
          <div className="segmented" role="radiogroup" aria-label="Default classification">
            {(["NON_RETURNABLE", "RETURNABLE"] as Classification[]).map((c) => (
              <button key={c} type="button" role="radio" aria-checked={draft.classification === c}
                className={`chip ${draft.classification === c ? "chip-active" : ""}`} onClick={() => up({ classification: c })}>
                {c === "RETURNABLE" ? "Returnable (tools, equipment)" : "Non-returnable (consumed)"}
              </button>
            ))}
          </div>
          {draft.classification === "RETURNABLE" ? (
            <Field label="Default return period (days)" hint="Blank uses the store default">
              <input className="input" type="number" min="0" max="365" value={draft.defaultReturnDays} onChange={(e) => up({ defaultReturnDays: e.target.value })} />
            </Field>
          ) : null}
        </fieldset>

        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="Cost price per issue unit (GHS)" hint="Goods received update it to the weighted average"><input className="input" type="number" min="0" step="0.01" value={draft.costPrice} onChange={(e) => up({ costPrice: e.target.value })} /></Field>
          <Field label="Reorder level"><input className="input" type="number" min="0" step="any" value={draft.reorderLevel} onChange={(e) => up({ reorderLevel: e.target.value })} /></Field>
          <Field label="Minimum level"><input className="input" type="number" min="0" step="any" value={draft.minLevel} onChange={(e) => up({ minLevel: e.target.value })} /></Field>
          <Field label="Maximum level"><input className="input" type="number" min="0" step="any" value={draft.maxLevel} onChange={(e) => up({ maxLevel: e.target.value })} /></Field>
          <Field label="Preferred supplier"><input className="input" value={draft.preferredSupplier} onChange={(e) => up({ preferredSupplier: e.target.value })} /></Field>
          <Field label="Storage location"><input className="input" value={draft.storageLocation} onChange={(e) => up({ storageLocation: e.target.value })} /></Field>
        </div>
        {item ? (
          <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={draft.active} onChange={(e) => up({ active: e.target.checked })} /> Active (inactive items cannot be requested)</label>
        ) : null}
      </div>
    </Drawer>
  );
}

// ---------------------------------------------------------------------------------------------- item drawer

type StockAction = { kind: "opening" | "adjust" | "release"; storeId: string };

function ItemDrawer({ itemId, stores, units, onClose, onEdit, onChanged }: {
  itemId: string | null; stores: Store[]; units: Unit[]; onClose: () => void; onEdit: (item: Item) => void; onChanged: () => void;
}) {
  const { authenticatedFetch } = useStaffSession();
  const { can } = useStoreAccess();
  const [detail, setDetail] = useState<ItemDetail | null>(null);
  const [error, setError] = useState("");
  const [action, setAction] = useState<StockAction | null>(null);

  const load = useCallback(async () => {
    if (!itemId) return;
    setError("");
    try {
      setDetail(await authenticatedFetch((s) => getItem(s, itemId)));
    } catch (err) {
      setError(errorMessage(err, "Could not load the item"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [itemId]);

  useEffect(() => {
    setDetail(null);
    void load();
  }, [load]);

  const item = detail?.item;
  const operable = stores.filter((s) => s.canOperate && s.active);

  return (
    <Drawer open={itemId !== null} title={item?.name ?? "Item"} onClose={onClose}
      footer={item && can("store.item.manage") ? <button type="button" className="btn btn-secondary btn-md" onClick={() => onEdit(item)}><Icon name="edit" size={16} /> Edit item</button> : undefined}>
      {error ? <ErrorState message={error} onRetry={load} /> : !item ? <TableSkeleton rows={4} /> : (
        <div className="grid gap-5">
          <dl className="grid grid-cols-2 gap-3">
            <Detail label="SKU" value={item.sku} />
            <Detail label="Barcode" value={item.barcode} />
            <Detail label="Category" value={[item.categoryName, item.subcategoryName].filter(Boolean).join(" / ")} />
            <Detail label="Type" value={<ClassBadge value={item.classification} />} />
            <Detail label="Issue unit" value={`${item.baseUnit.name} (${item.baseUnit.code})`} />
            <Detail label="Conversions" value={item.conversions.filter((c) => c.unitId !== item.baseUnit.id).map((c) => `1 ${c.code} = ${qty(c.factor)} ${item.baseUnit.code}`).join(", ")} />
            <Detail label="Cost per unit" value={item.costPrice === null ? null : formatMoney(item.costPrice)} />
            <Detail label="Reorder / min / max" value={`${qty(item.reorderLevel)} / ${qty(item.minLevel)} / ${qty(item.maxLevel)}`} />
            <Detail label="Supplies kitchen" value={item.ingredientId ? `${item.ingredientName ?? "Ingredient"} (1 ${item.baseUnit.code} = ${qty(item.ingredientFactor)} ${item.ingredientUnit ?? ""})` : "—"} />
            <Detail label="Return period" value={item.classification === "RETURNABLE" ? (item.defaultReturnDays === null ? "Store default" : `${item.defaultReturnDays} days`) : "—"} />
            <Detail label="Updated" value={formatDateTime(item.updatedAt)} />
          </dl>

          <section className="grid gap-2">
            <h3 className="heading-sm">Stock by store</h3>
            {detail.balances.length === 0 ? <p className="text-sm text-ink-muted">No stock recorded in any store you can see.</p> : (
              <table className="data-table">
                <thead><tr><th>Store</th><th className="text-right">Available</th><th className="text-right">On loan</th><th className="text-right">Quarantine</th><th /></tr></thead>
                <tbody>
                  {detail.balances.map((b) => {
                    const store = stores.find((s) => s.id === b.storeId);
                    return (
                      <tr key={b.storeId}>
                        <td>{b.storeName}<p className="text-xs text-ink-muted">{b.branchName}</p></td>
                        <td className="text-right tabular">{qty(b.available)}</td>
                        <td className="text-right tabular">{qty(b.onLoan)}</td>
                        <td className="text-right tabular">{qty(b.quarantine)}</td>
                        <td className="text-right">
                          {store?.canOperate && can("store.stock.adjust") ? <button type="button" className="btn btn-ghost btn-sm" onClick={() => setAction({ kind: "adjust", storeId: b.storeId })}>Adjust</button> : null}
                          {store?.canOperate && b.quarantine > 0 && can("store.quarantine.review") ? <button type="button" className="btn btn-ghost btn-sm" onClick={() => setAction({ kind: "release", storeId: b.storeId })}>Release</button> : null}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            )}
            {can("store.stock.opening") ? (
              <div className="flex flex-wrap gap-2">
                {operable.filter((s) => !detail.balances.some((b) => b.storeId === s.id)).map((s) => (
                  <button key={s.id} type="button" className="btn btn-secondary btn-sm" onClick={() => setAction({ kind: "opening", storeId: s.id })}>
                    <Icon name="plus" size={14} /> Opening stock in {s.name}
                  </button>
                ))}
              </div>
            ) : null}
          </section>
        </div>
      )}
      {item && action ? (
        <StockActionModal action={action} item={item} units={units} storeName={stores.find((s) => s.id === action.storeId)?.name ?? "store"}
          onClose={() => setAction(null)} onDone={() => { setAction(null); void load(); onChanged(); }} />
      ) : null}
    </Drawer>
  );
}

function StockActionModal({ action, item, units, storeName, onClose, onDone }: {
  action: StockAction; item: Item; units: Unit[]; storeName: string; onClose: () => void; onDone: () => void;
}) {
  const { authenticatedFetch } = useStaffSession();
  const [quantity, setQuantity] = useState("");
  const [unitId, setUnitId] = useState("");
  const [unitCost, setUnitCost] = useState("");
  const [mode, setMode] = useState<"count" | "delta" | "wastage">("count");
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const unitChoices = [item.baseUnit, ...item.conversions.filter((c) => c.unitId !== item.baseUnit.id).map((c) => units.find((u) => u.id === c.unitId)).filter((u): u is Unit => !!u)];
  const title = action.kind === "opening" ? `Opening stock · ${storeName}` : action.kind === "release" ? `Release from quarantine · ${storeName}` : `Adjust stock · ${storeName}`;

  async function submit() {
    setBusy(true);
    setError("");
    try {
      const n = Number(quantity);
      if (action.kind === "opening") {
        await authenticatedFetch((s) => recordOpening(s, { storeId: action.storeId, itemId: item.id, quantity: n, unitId: unitId || null, unitCost: unitCost ? Number(unitCost) : null, note: reason || undefined }));
      } else if (action.kind === "release") {
        await authenticatedFetch((s) => releaseQuarantine(s, { storeId: action.storeId, itemId: item.id, quantity: n, reason }));
      } else {
        await authenticatedFetch((s) => recordAdjustment(s, {
          storeId: action.storeId, itemId: item.id, type: mode === "wastage" ? "WASTAGE" : "STOCK_ADJUSTMENT",
          quantity: mode === "count" ? null : n, countedQuantity: mode === "count" ? n : null, unitId: unitId || null, reason,
        }));
      }
      onDone();
    } catch (err) {
      setError(errorMessage(err, "Could not record the stock change"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open title={title} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onClose} disabled={busy}>Cancel</button>
          <button type="button" className="btn btn-primary btn-sm" onClick={() => void submit()}
            disabled={busy || quantity === "" || (action.kind !== "opening" && !reason.trim())}>{busy ? "Saving…" : "Record"}</button>
        </>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <p className="text-sm text-ink-soft">{item.name} ({item.sku}). Every change is written to the stock ledger and cannot be edited later.</p>
        {action.kind === "adjust" ? (
          <div className="segmented" role="radiogroup" aria-label="Adjustment type">
            <button type="button" role="radio" aria-checked={mode === "count"} className={`chip ${mode === "count" ? "chip-active" : ""}`} onClick={() => setMode("count")}>Stock count</button>
            <button type="button" role="radio" aria-checked={mode === "delta"} className={`chip ${mode === "delta" ? "chip-active" : ""}`} onClick={() => setMode("delta")}>Add / remove</button>
            <button type="button" role="radio" aria-checked={mode === "wastage"} className={`chip ${mode === "wastage" ? "chip-active" : ""}`} onClick={() => setMode("wastage")}>Wastage</button>
          </div>
        ) : null}
        <div className="grid grid-cols-[1fr_10rem] gap-2">
          <Field label={action.kind === "adjust" && mode === "count" ? "Counted quantity" : action.kind === "adjust" && mode === "delta" ? "Change (+ or −)" : "Quantity"}>
            <input className="input" type="number" step="any" value={quantity} onChange={(e) => setQuantity(e.target.value)} />
          </Field>
          {action.kind !== "release" ? (
            <Field label="Unit">
              <select className="select" value={unitId} onChange={(e) => setUnitId(e.target.value)}>
                {unitChoices.map((u) => <option key={u.id} value={u.id === item.baseUnit.id ? "" : u.id}>{u.code}</option>)}
              </select>
            </Field>
          ) : <Field label="Unit"><input className="input" value={item.baseUnit.code} disabled /></Field>}
        </div>
        {action.kind === "opening" ? (
          <Field label="Cost per entered unit (GHS)" hint="Optional; sets the item cost if it has none"><input className="input" type="number" min="0" step="0.01" value={unitCost} onChange={(e) => setUnitCost(e.target.value)} /></Field>
        ) : null}
        <Field label={action.kind === "opening" ? "Note" : "Reason"}><textarea className="input" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} maxLength={500} /></Field>
      </div>
    </Modal>
  );
}
