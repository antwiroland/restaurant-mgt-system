"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { Suspense, useCallback, useEffect, useState } from "react";
import { Icon } from "@/components/Icon";
import { Modal } from "@/components/Modal";
import { EmptyState, ErrorState, PageHeader, humanize } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { useStoreAccess } from "@/features/store/StoreAccessContext";
import { Field, Pager, SearchBox, StoreBadge, StoreTabs, TableSkeleton, errorMessage, formatDate, formatDateTime, useDebounced } from "@/features/store/ui";
import { formatMoney } from "@/lib/brand";
import {
  CONDITIONS, WRITE_OFF_KINDS, decideWriteOff, getBalances, getDepartments, getIssuedForConsumption, getObligations, getReturns, getStores,
  getWaybills, getWriteOffs, newRequestKey, type IssuedLine, type WaybillSummary,
  qty, recordReturn, releaseQuarantine, requestWriteOff,
  type Balance, type DepartmentOption, type ItemCondition, type Obligation, type ObligationFilters, type Page, type ReturnView, type Store,
  type WriteOff, type WriteOffKind, type WriteOffStatus,
} from "@/lib/storeApi";

type Tab = "outstanding" | "history" | "writeoffs" | "quarantine";

export default function ReturnsPage() {
  return (
    <Suspense fallback={<TableSkeleton />}>
      <Returns />
    </Suspense>
  );
}

function Returns() {
  const params = useSearchParams();
  const { can } = useStoreAccess();
  const [tab, setTab] = useState<Tab>(() => (["outstanding", "history", "writeoffs", "quarantine"].includes(params.get("tab") ?? "") ? params.get("tab") as Tab : "outstanding"));
  const [stores, setStores] = useState<Store[]>([]);
  const { authenticatedFetch } = useStaffSession();
  const [consumables, setConsumables] = useState(params.get("waybillId") !== null);
  const [historyKey, setHistoryKey] = useState(0);

  useEffect(() => {
    void authenticatedFetch((s) => getStores(s)).then(setStores).catch(() => setStores([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const tabs: { key: Tab; label: string; show: boolean }[] = [
    { key: "outstanding", label: "Returnable items out", show: true },
    { key: "history", label: "Returns received", show: true },
    { key: "writeoffs", label: "Write-offs", show: can("store.writeoff.request", "store.writeoff.approve", "store.return.process", "store.audit.view", "store.reports.view") },
    { key: "quarantine", label: "Quarantine", show: can("store.view") },
  ];

  return (
    <div className="grid gap-6">
      <PageHeader eyebrow="Store & Inventory" title="Returns & write-offs" icon="refresh"
        description="Returnable items stay on the recipient's record until they come back or a manager approves a write-off. Unused consumables can also come back against the waybill they were issued on. Nothing is cleared automatically."
        actions={can("store.return.process") ? (
          <button type="button" className="btn btn-secondary btn-md" onClick={() => setConsumables(true)}>
            <Icon name="refresh" size={16} /> Return consumables
          </button>
        ) : undefined} />
      <StoreTabs />
      <div className="segmented flex-wrap" role="tablist">
        {tabs.filter((t) => t.show).map((t) => <button key={t.key} type="button" role="tab" aria-selected={tab === t.key} onClick={() => setTab(t.key)}>{t.label}</button>)}
      </div>
      {tab === "outstanding" ? <Outstanding stores={stores} initialState={(params.get("state") as ObligationFilters["state"]) ?? "open"} /> : null}
      {tab === "history" ? <History key={historyKey} stores={stores} /> : null}
      {consumables ? (
        <ConsumableReturnModal initialWaybillId={params.get("waybillId")} onClose={() => setConsumables(false)}
          onDone={() => { setConsumables(false); setTab("history"); setHistoryKey((k) => k + 1); }} />
      ) : null}
      {tab === "writeoffs" ? <WriteOffs stores={stores} /> : null}
      {tab === "quarantine" ? <Quarantine stores={stores} /> : null}
    </div>
  );
}

// ---------------------------------------------------------------------------------------------- outstanding

function Outstanding({ stores, initialState }: { stores: Store[]; initialState: ObligationFilters["state"] }) {
  const { authenticatedFetch } = useStaffSession();
  const { can } = useStoreAccess();
  const [search, setSearch] = useState("");
  const q = useDebounced(search);
  const [filters, setFilters] = useState<ObligationFilters>({ state: initialState, page: 0, size: 25 });
  const [departments, setDepartments] = useState<DepartmentOption[]>([]);
  const [data, setData] = useState<Page<Obligation> | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [selected, setSelected] = useState<Obligation[]>([]);
  const [returning, setReturning] = useState(false);
  const [writingOff, setWritingOff] = useState<Obligation | null>(null);

  useEffect(() => {
    void authenticatedFetch((s) => getDepartments(s)).then(setDepartments).catch(() => setDepartments([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      setData(await authenticatedFetch((s) => getObligations(s, { ...filters, q })));
    } catch (err) {
      setError(errorMessage(err, "Could not load returnable items"));
    } finally {
      setLoading(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [filters, q]);

  useEffect(() => { void load(); }, [load]);
  const set = (patch: Partial<ObligationFilters>) => setFilters((f) => ({ ...f, ...patch, page: patch.page ?? 0 }));
  const canReturn = can("store.return.process");
  const canWriteOff = can("store.writeoff.request");
  const toggle = (o: Obligation) => setSelected((cur) => (cur.some((x) => x.id === o.id) ? cur.filter((x) => x.id !== o.id) : [...cur, o]));
  const selectable = (o: Obligation) => canReturn && o.waybillSigned && o.qtyOutstanding - o.qtyPendingWriteOff > 0
    && (selected.length === 0 || selected[0].storeId === o.storeId);

  return (
    <section className="panel grid gap-4">
      <div className="grid gap-3 md:grid-cols-[minmax(0,2fr)_repeat(5,minmax(0,1fr))]">
        <SearchBox value={search} onChange={setSearch} placeholder="Item, waybill or person" />
        <select className="select" aria-label="State" value={filters.state} onChange={(e) => set({ state: e.target.value as ObligationFilters["state"] })}>
          <option value="open">Outstanding</option>
          <option value="overdue">Overdue only</option>
          <option value="closed">Returned / closed</option>
          <option value="all">All</option>
        </select>
        <select className="select" aria-label="Store" value={filters.storeId ?? ""} onChange={(e) => set({ storeId: e.target.value || undefined })}>
          <option value="">All stores</option>
          {stores.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
        </select>
        <select className="select" aria-label="Department" value={filters.departmentId ?? ""} onChange={(e) => set({ departmentId: e.target.value || undefined })}>
          <option value="">All departments</option>
          {departments.map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
        </select>
        <input className="input" type="date" aria-label="Due from" value={filters.dueFrom ?? ""} onChange={(e) => set({ dueFrom: e.target.value || undefined })} />
        <input className="input" type="date" aria-label="Due to" value={filters.dueTo ?? ""} onChange={(e) => set({ dueTo: e.target.value || undefined })} />
      </div>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <label className="flex items-center gap-2 text-sm text-ink-soft"><input type="checkbox" checked={!!filters.mine} onChange={(e) => set({ mine: e.target.checked })} /> Only items issued to me</label>
        {canReturn ? (
          <button type="button" className="btn btn-primary btn-sm" disabled={selected.length === 0} onClick={() => setReturning(true)}>
            <Icon name="refresh" size={14} /> Record return{selected.length ? ` (${selected.length})` : ""}
          </button>
        ) : null}
      </div>

      {error ? <ErrorState message={error} onRetry={load} /> : !data && loading ? <TableSkeleton /> : data && data.items.length === 0 ? (
        <EmptyState icon="checkCircle" title={filters.state === "overdue" ? "Nothing is overdue" : "No returnable items here"} />
      ) : data ? (
        <>
          <div className={`overflow-x-auto ${loading ? "opacity-60" : ""}`}>
            <table className="data-table">
              <thead><tr>{canReturn ? <th className="w-8" /> : null}<th>Item</th><th>Held by</th><th>Waybill</th><th className="text-right">Issued</th><th className="text-right">Returned</th><th className="text-right">Written off</th><th className="text-right">Outstanding</th><th>Due</th><th>Status</th><th /></tr></thead>
              <tbody>
                {data.items.map((o) => (
                  <tr key={o.id}>
                    {canReturn ? (
                      <td><input type="checkbox" aria-label={`Select ${o.itemName}`} checked={selected.some((x) => x.id === o.id)} disabled={!selectable(o) && !selected.some((x) => x.id === o.id)} onChange={() => toggle(o)} /></td>
                    ) : null}
                    <td className="font-semibold">{o.itemName}<p className="text-xs text-ink-muted">{o.sku} · {o.storeName}</p></td>
                    <td>{o.recipientName}<p className="text-xs text-ink-muted">{o.departmentName}</p></td>
                    <td><Link href={`/store/waybills/${o.waybillId}`} className="tabular hover:text-brand">{o.waybillNo}</Link>{!o.waybillSigned ? <p className="text-xs text-warning-on">not signed</p> : null}</td>
                    <td className="text-right tabular">{qty(o.qtyIssued)} {o.unitCode}</td>
                    <td className="text-right tabular">{qty(o.qtyReturned)}</td>
                    <td className="text-right tabular">{qty(o.qtyWrittenOff)}{o.qtyPendingWriteOff > 0 ? <p className="text-xs text-warning-on">{qty(o.qtyPendingWriteOff)} pending</p> : null}</td>
                    <td className="text-right tabular font-semibold">{qty(o.qtyOutstanding)}</td>
                    <td>
                      <span className={o.overdue ? "font-semibold text-danger-on" : ""}>{formatDate(o.expectedReturnDate)}</span>
                      {o.overdue ? <p className="text-xs text-danger-on">{o.daysOverdue} days overdue</p> : null}
                    </td>
                    <td><StoreBadge status={o.status} /></td>
                    <td>
                      {canWriteOff && o.waybillSigned && o.qtyOutstanding - o.qtyPendingWriteOff > 0 ? (
                        <button type="button" className="btn btn-ghost btn-sm" onClick={() => setWritingOff(o)}>Report missing</button>
                      ) : null}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pager page={data.page} size={data.size} total={data.total} onPage={(page) => set({ page })} />
        </>
      ) : null}
      {returning ? <ReturnModal obligations={selected} onClose={() => setReturning(false)} onDone={() => { setReturning(false); setSelected([]); void load(); }} /> : null}
      {writingOff ? (
        <WriteOffModal obligation={writingOff} departments={departments} onClose={() => setWritingOff(null)} onDone={() => { setWritingOff(null); void load(); }} />
      ) : null}
    </section>
  );
}

/** Unused items issued for consumption, returned against the waybill line they were issued on. */
function ConsumableReturnModal({ initialWaybillId, onClose, onDone }: { initialWaybillId: string | null; onClose: () => void; onDone: () => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [search, setSearch] = useState("");
  const q = useDebounced(search);
  const [matches, setMatches] = useState<WaybillSummary[]>([]);
  const [waybillId, setWaybillId] = useState(initialWaybillId ?? "");
  const [lines, setLines] = useState<(IssuedLine & { quantity: string; condition: ItemCondition; notes: string })[]>([]);
  const [notes, setNotes] = useState("");
  const [requestKey] = useState(newRequestKey());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    if (waybillId || q.trim().length < 2) { setMatches([]); return; }
    void authenticatedFetch((s) => getWaybills(s, { q, size: 10 })).then((p) => setMatches(p.items)).catch(() => setMatches([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [q, waybillId]);

  useEffect(() => {
    if (!waybillId) { setLines([]); return; }
    setError("");
    void authenticatedFetch((s) => getIssuedForConsumption(s, waybillId))
      .then((ls) => setLines(ls.map((l) => ({ ...l, quantity: "", condition: "GOOD" as ItemCondition, notes: "" }))))
      .catch((err) => { setLines([]); setError(errorMessage(err, "Could not load the waybill")); });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [waybillId]);

  const chosen = lines.filter((l) => Number(l.quantity) > 0);
  const invalid = chosen.length === 0 || lines.some((l) => l.quantity.trim() !== "" && (Number(l.quantity) < 0 || Number(l.quantity) > l.qtyReturnable))
    || chosen.some((l) => l.condition !== "GOOD" && !l.notes.trim());
  const update = (i: number, patch: Partial<(typeof lines)[number]>) => setLines((ls) => ls.map((x, j) => (j === i ? { ...x, ...patch } : x)));

  async function save() {
    setBusy(true);
    setError("");
    try {
      await authenticatedFetch((s) => recordReturn(s, {
        requestKey, notes: notes.trim() || null,
        lines: chosen.map((l) => ({ waybillItemId: l.waybillItemId, quantity: Number(l.quantity), condition: l.condition, notes: l.notes.trim() || null })),
      }));
      onDone();
    } catch (err) {
      setError(errorMessage(err, "Could not record the return"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open title="Return consumables" onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onClose} disabled={busy}>Cancel</button>
          <button type="button" className="btn btn-primary btn-sm" onClick={() => void save()} disabled={busy || invalid}>{busy ? "Saving…" : "Record return"}</button>
        </>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <p className="text-sm text-ink-soft">Good items go back to available stock; anything else goes to quarantine for review. Each return stays linked to its original waybill and requisition.</p>
        {!waybillId ? (
          <>
            <SearchBox value={search} onChange={setSearch} placeholder="Waybill or requisition number" />
            {matches.length > 0 ? (
              <ul className="grid divide-y divide-line rounded-lg border border-line">
                {matches.map((w) => (
                  <li key={w.id}>
                    <button type="button" className="w-full px-3 py-2 text-left text-sm hover:bg-ivory" onClick={() => setWaybillId(w.id)}>
                      <span className="font-semibold">{w.number}</span> · {w.requisitionNo} · {w.departmentName ?? "—"} · {formatDateTime(w.issuedAt)}
                    </button>
                  </li>
                ))}
              </ul>
            ) : null}
          </>
        ) : (
          <>
            <button type="button" className="btn btn-ghost btn-sm justify-self-start" onClick={() => { setWaybillId(""); setSearch(""); }}>Choose another waybill</button>
            {lines.length === 0 && !error ? <p className="text-sm text-ink-muted">This waybill has no items issued for consumption.</p> : null}
            {lines.length > 0 && !lines[0].received ? <p className="alert alert-warning">Waybill {lines[0].waybillNo} has not been signed for yet, so nothing can be returned against it.</p> : null}
            {lines.map((l, i) => (
              <div key={l.waybillItemId} className="grid gap-2 rounded-lg border border-line p-3">
                <p className="text-sm font-semibold">{l.itemName} <span className="font-normal text-ink-muted">· {l.waybillNo} · issued {qty(l.qtyIssued)} {l.unitCode}, {qty(l.qtyReturnable)} can come back</span></p>
                <div className="grid grid-cols-2 gap-2">
                  <Field label={`Quantity (${l.unitCode ?? ""})`}>
                    <input className="input" type="number" min="0" max={l.qtyReturnable} step={l.allowsDecimal ? "any" : "1"} value={l.quantity}
                      disabled={l.qtyReturnable <= 0} onChange={(e) => update(i, { quantity: e.target.value })} />
                  </Field>
                  <Field label="Condition">
                    <select className="select" value={l.condition} onChange={(e) => update(i, { condition: e.target.value as ItemCondition })}>
                      {CONDITIONS.map((c) => <option key={c} value={c}>{humanize(c)}</option>)}
                    </select>
                  </Field>
                </div>
                {l.condition !== "GOOD" && Number(l.quantity) > 0 ? (
                  <Field label="Describe the condition"><input className="input" value={l.notes} onChange={(e) => update(i, { notes: e.target.value })} maxLength={500} /></Field>
                ) : null}
              </div>
            ))}
            <Field label="Notes"><textarea className="input" rows={2} value={notes} onChange={(e) => setNotes(e.target.value)} maxLength={1000} /></Field>
          </>
        )}
      </div>
    </Modal>
  );
}

function ReturnModal({ obligations, onClose, onDone }: { obligations: Obligation[]; onClose: () => void; onDone: () => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [lines, setLines] = useState(() => obligations.map((o) => ({ obligation: o, quantity: String(o.qtyOutstanding - o.qtyPendingWriteOff), condition: "GOOD" as ItemCondition, notes: "" })));
  const [notes, setNotes] = useState("");
  const [requestKey] = useState(newRequestKey());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const people = new Set(obligations.map((o) => o.recipientId));

  async function save() {
    setBusy(true);
    setError("");
    try {
      await authenticatedFetch((s) => recordReturn(s, {
        requestKey, notes: notes || null, returnedByUserId: people.size === 1 ? obligations[0].recipientId : null,
        returnedByName: people.size === 1 ? null : obligations.map((o) => o.recipientName).filter(Boolean).join(", "),
        lines: lines.map((l) => ({ obligationId: l.obligation.id, quantity: Number(l.quantity), condition: l.condition, notes: l.notes || null })),
      }));
      onDone();
    } catch (err) {
      setError(errorMessage(err, "Could not record the return"));
    } finally {
      setBusy(false);
    }
  }

  const invalid = lines.some((l) => !(Number(l.quantity) > 0) || (l.condition !== "GOOD" && !l.notes.trim()));

  return (
    <Modal open title="Record return" onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onClose} disabled={busy}>Cancel</button>
          <button type="button" className="btn btn-primary btn-sm" onClick={() => void save()} disabled={busy || invalid}>{busy ? "Saving…" : "Record return"}</button>
        </>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <p className="text-sm text-ink-soft">Good items go straight back to available stock. Anything damaged, incomplete or unusable goes to quarantine for review.</p>
        {lines.map((l, i) => (
          <div key={l.obligation.id} className="grid gap-2 rounded-lg border border-line p-3">
            <p className="text-sm font-semibold">{l.obligation.itemName} <span className="font-normal text-ink-muted">· {l.obligation.waybillNo} · {qty(l.obligation.qtyOutstanding)} {l.obligation.unitCode} outstanding</span></p>
            <div className="grid grid-cols-2 gap-2">
              <Field label={`Quantity (${l.obligation.unitCode})`}>
                <input className="input" type="number" min="0" step={l.obligation.decimalUnit ? "any" : "1"} value={l.quantity} onChange={(e) => setLines((ls) => ls.map((x, j) => (j === i ? { ...x, quantity: e.target.value } : x)))} />
              </Field>
              <Field label="Condition">
                <select className="select" value={l.condition} onChange={(e) => setLines((ls) => ls.map((x, j) => (j === i ? { ...x, condition: e.target.value as ItemCondition } : x)))}>
                  {CONDITIONS.map((c) => <option key={c} value={c}>{humanize(c)}</option>)}
                </select>
              </Field>
            </div>
            {l.condition !== "GOOD" ? (
              <Field label="Describe the condition"><input className="input" value={l.notes} onChange={(e) => setLines((ls) => ls.map((x, j) => (j === i ? { ...x, notes: e.target.value } : x)))} maxLength={500} /></Field>
            ) : null}
          </div>
        ))}
        <Field label="Notes"><textarea className="input" rows={2} value={notes} onChange={(e) => setNotes(e.target.value)} maxLength={1000} /></Field>
      </div>
    </Modal>
  );
}

function WriteOffModal({ obligation, quarantine, departments, onClose, onDone }: {
  obligation?: Obligation; quarantine?: Balance; departments: DepartmentOption[]; onClose: () => void; onDone: () => void;
}) {
  const { authenticatedFetch } = useStaffSession();
  const max = obligation ? obligation.qtyOutstanding - obligation.qtyPendingWriteOff : quarantine?.quarantine ?? 0;
  const [quantity, setQuantity] = useState(String(max));
  const [kind, setKind] = useState<WriteOffKind>(obligation ? "MISSING" : "DAMAGED");
  const [reason, setReason] = useState("");
  const [comments, setComments] = useState("");
  const [departmentId, setDepartmentId] = useState(obligation?.departmentId ?? "");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function save() {
    setBusy(true);
    setError("");
    try {
      await authenticatedFetch((s) => requestWriteOff(s, {
        source: obligation ? "OBLIGATION" : "QUARANTINE", obligationId: obligation?.id ?? null, storeId: quarantine?.storeId ?? null,
        itemId: quarantine?.itemId ?? null, quantity: Number(quantity), kind, reason, comments: comments || null,
        responsibleDepartmentId: departmentId || null, responsibleUserId: obligation?.recipientId ?? null,
      }));
      onDone();
    } catch (err) {
      setError(errorMessage(err, "Could not report the write-off"));
    } finally {
      setBusy(false);
    }
  }

  const name = obligation?.itemName ?? quarantine?.itemName;
  return (
    <Modal open title={`Report write-off · ${name}`} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onClose} disabled={busy}>Cancel</button>
          <button type="button" className="btn btn-primary btn-sm" onClick={() => void save()} disabled={busy || !reason.trim() || !(Number(quantity) > 0) || (!obligation && !departmentId)}>
            {busy ? "Sending…" : "Send for approval"}
          </button>
        </>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <p className="text-sm text-ink-soft">Nothing leaves the records until another authorised person approves this.{obligation ? ` Responsible: ${obligation.recipientName}.` : ""}</p>
        <div className="grid grid-cols-2 gap-2">
          <Field label={`Quantity (max ${qty(max)})`}><input className="input" type="number" min="0" max={max} step="any" value={quantity} onChange={(e) => setQuantity(e.target.value)} /></Field>
          <Field label="What happened">
            <select className="select" value={kind} onChange={(e) => setKind(e.target.value as WriteOffKind)}>
              {WRITE_OFF_KINDS.map((k) => <option key={k} value={k}>{humanize(k)}</option>)}
            </select>
          </Field>
        </div>
        <Field label="Responsible department">
          <select className="select" value={departmentId} onChange={(e) => setDepartmentId(e.target.value)}>
            <option value="">{obligation ? "Same as the issue" : "Choose department"}</option>
            {departments.map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
          </select>
        </Field>
        <Field label="Reason"><input className="input" value={reason} onChange={(e) => setReason(e.target.value)} maxLength={500} /></Field>
        <Field label="Comments"><textarea className="input" rows={2} value={comments} onChange={(e) => setComments(e.target.value)} maxLength={1000} /></Field>
      </div>
    </Modal>
  );
}

// ---------------------------------------------------------------------------------------------- history

function History({ stores }: { stores: Store[] }) {
  const { authenticatedFetch } = useStaffSession();
  const [storeId, setStoreId] = useState("");
  const [page, setPage] = useState(0);
  const [data, setData] = useState<Page<ReturnView> | null>(null);
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    setError("");
    try {
      setData(await authenticatedFetch((s) => getReturns(s, { storeId: storeId || undefined, page, size: 25 })));
    } catch (err) {
      setError(errorMessage(err, "Could not load returns"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [storeId, page]);

  useEffect(() => { void load(); }, [load]);

  return (
    <section className="panel grid gap-4">
      <select className="select max-w-xs" aria-label="Store" value={storeId} onChange={(e) => { setStoreId(e.target.value); setPage(0); }}>
        <option value="">All stores</option>
        {stores.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
      </select>
      {error ? <ErrorState message={error} onRetry={load} /> : !data ? <TableSkeleton /> : data.items.length === 0 ? <EmptyState icon="refresh" title="No returns recorded" /> : (
        <>
          <div className="overflow-x-auto">
            <table className="data-table">
              <thead><tr><th>Return</th><th>Received</th><th>Returned by</th><th>Items</th></tr></thead>
              <tbody>
                {data.items.map((r) => (
                  <tr key={r.id}>
                    <td className="font-semibold tabular">{r.number}<p className="text-xs font-normal text-ink-muted">{r.storeName}</p></td>
                    <td>{formatDateTime(r.receivedAt)}<p className="text-xs text-ink-muted">by {r.receivedByName}</p></td>
                    <td>{r.returnedByName}<p className="text-xs text-ink-muted">{r.departmentName}</p></td>
                    <td>
                      <ul className="grid gap-0.5 text-sm">
                        {r.lines.map((l) => (
                          <li key={l.obligationId}>{qty(l.quantity)} {l.unitCode} {l.itemName} <span className={l.condition === "GOOD" ? "text-success-on" : "text-warning-on"}>· {humanize(l.condition)}</span>{l.notes ? <span className="text-ink-muted"> · {l.notes}</span> : null}</li>
                        ))}
                      </ul>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pager page={data.page} size={data.size} total={data.total} onPage={setPage} />
        </>
      )}
    </section>
  );
}

// ---------------------------------------------------------------------------------------------- write-offs

function WriteOffs({ stores }: { stores: Store[] }) {
  const { authenticatedFetch } = useStaffSession();
  const { can, access } = useStoreAccess();
  const [status, setStatus] = useState<WriteOffStatus | "">("PENDING_APPROVAL");
  const [storeId, setStoreId] = useState("");
  const [page, setPage] = useState(0);
  const [data, setData] = useState<Page<WriteOff> | null>(null);
  const [error, setError] = useState("");
  const [deciding, setDeciding] = useState<{ writeOff: WriteOff; decision: "approve" | "reject" } | null>(null);

  const load = useCallback(async () => {
    setError("");
    try {
      setData(await authenticatedFetch((s) => getWriteOffs(s, { status, storeId: storeId || undefined, page, size: 25 })));
    } catch (err) {
      setError(errorMessage(err, "Could not load write-offs"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [status, storeId, page]);

  useEffect(() => { void load(); }, [load]);
  const canDecide = can("store.writeoff.approve");

  return (
    <section className="panel grid gap-4">
      <div className="flex flex-wrap gap-3">
        <select className="select max-w-xs" aria-label="Status" value={status} onChange={(e) => { setStatus(e.target.value as WriteOffStatus | ""); setPage(0); }}>
          <option value="PENDING_APPROVAL">Waiting for approval</option>
          <option value="APPROVED">Approved</option>
          <option value="REJECTED">Rejected</option>
          <option value="">All</option>
        </select>
        <select className="select max-w-xs" aria-label="Store" value={storeId} onChange={(e) => { setStoreId(e.target.value); setPage(0); }}>
          <option value="">All stores</option>
          {stores.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
        </select>
      </div>
      {error ? <ErrorState message={error} onRetry={load} /> : !data ? <TableSkeleton /> : data.items.length === 0 ? <EmptyState icon="checkCircle" title="No write-offs here" /> : (
        <>
          <div className="overflow-x-auto">
            <table className="data-table">
              <thead><tr><th>Write-off</th><th>Item</th><th className="text-right">Quantity</th><th className="text-right">Value</th><th>Responsible</th><th>Reason</th><th>Status</th><th /></tr></thead>
              <tbody>
                {data.items.map((w) => (
                  <tr key={w.id} data-record-id={w.id}>
                    <td className="tabular font-semibold">{w.number}<p className="text-xs font-normal text-ink-muted">{humanize(w.kind)} · {w.waybillNo ?? "quarantine"}</p></td>
                    <td>{w.itemName}<p className="text-xs text-ink-muted">{w.storeName}</p></td>
                    <td className="text-right tabular">{qty(w.quantity)} {w.unitCode}</td>
                    <td className="text-right tabular">{w.value === null ? "—" : formatMoney(w.value)}</td>
                    <td>{[w.responsibleUserName, w.responsibleDepartmentName].filter(Boolean).join(" · ")}</td>
                    <td className="max-w-xs">{w.reason}<p className="text-xs text-ink-muted">Reported by {w.requestedByName}, {formatDateTime(w.requestedAt)}</p>
                      {w.decidedByName ? <p className="text-xs text-ink-muted">{humanize(w.status)} by {w.decidedByName}{w.decisionComment ? `: ${w.decisionComment}` : ""}</p> : null}</td>
                    <td><StoreBadge status={w.status} /></td>
                    <td className="whitespace-nowrap">
                      {canDecide && w.status === "PENDING_APPROVAL" && w.requestedById !== access?.userId ? (
                        <>
                          <button type="button" className="btn btn-primary btn-sm" onClick={() => setDeciding({ writeOff: w, decision: "approve" })}>Approve</button>
                          <button type="button" className="btn btn-ghost btn-sm" onClick={() => setDeciding({ writeOff: w, decision: "reject" })}>Reject</button>
                        </>
                      ) : null}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pager page={data.page} size={data.size} total={data.total} onPage={setPage} />
        </>
      )}
      {deciding ? <DecideModal {...deciding} onClose={() => setDeciding(null)} onDone={() => { setDeciding(null); void load(); }} /> : null}
    </section>
  );
}

function DecideModal({ writeOff, decision, onClose, onDone }: { writeOff: WriteOff; decision: "approve" | "reject"; onClose: () => void; onDone: () => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [comment, setComment] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function confirm() {
    setBusy(true);
    setError("");
    try {
      await authenticatedFetch((s) => decideWriteOff(s, writeOff.id, decision, { comment: comment || undefined, version: writeOff.version }));
      onDone();
    } catch (err) {
      setError(errorMessage(err, "Could not record the decision"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open title={`${decision === "approve" ? "Approve" : "Reject"} ${writeOff.number}`} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onClose} disabled={busy}>Back</button>
          <button type="button" className={`btn ${decision === "approve" ? "btn-danger" : "btn-primary"} btn-sm`} onClick={() => void confirm()} disabled={busy || (decision === "reject" && !comment.trim())}>
            {busy ? "Saving…" : decision === "approve" ? "Approve write-off" : "Reject"}
          </button>
        </>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <p className="text-sm">{qty(writeOff.quantity)} {writeOff.unitCode} {writeOff.itemName} ({humanize(writeOff.kind).toLowerCase()}){writeOff.value !== null ? `, ${formatMoney(writeOff.value)} at cost` : ""}.</p>
        <p className="text-sm text-ink-soft">{decision === "approve" ? "Approving removes the quantity from stock records permanently and closes it on the recipient's record." : "The quantity stays outstanding."}</p>
        <Field label={decision === "reject" ? "Reason" : "Comment (optional)"}><textarea className="input" rows={3} value={comment} onChange={(e) => setComment(e.target.value)} maxLength={500} /></Field>
      </div>
    </Modal>
  );
}

// ---------------------------------------------------------------------------------------------- quarantine

function Quarantine({ stores }: { stores: Store[] }) {
  const { authenticatedFetch } = useStaffSession();
  const { can } = useStoreAccess();
  const [data, setData] = useState<Page<Balance> | null>(null);
  const [error, setError] = useState("");
  const [departments, setDepartments] = useState<DepartmentOption[]>([]);
  const [releasing, setReleasing] = useState<Balance | null>(null);
  const [writingOff, setWritingOff] = useState<Balance | null>(null);

  const load = useCallback(async () => {
    setError("");
    try {
      setData(await authenticatedFetch((s) => getBalances(s, { quarantineOnly: true, size: 200 })));
    } catch (err) {
      setError(errorMessage(err, "Could not load quarantined stock"));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    void load();
    void authenticatedFetch((s) => getDepartments(s)).then(setDepartments).catch(() => setDepartments([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [load]);

  const operable = new Set(stores.filter((s) => s.canOperate).map((s) => s.id));

  return (
    <section className="panel grid gap-4">
      <p className="text-sm text-ink-soft">Damaged or questionable stock is kept apart from available stock until it is released after review or written off.</p>
      {error ? <ErrorState message={error} onRetry={load} /> : !data ? <TableSkeleton /> : data.items.length === 0 ? <EmptyState icon="checkCircle" title="Nothing in quarantine" /> : (
        <table className="data-table">
          <thead><tr><th>Item</th><th>Store</th><th className="text-right">In quarantine</th><th className="text-right">Value</th><th /></tr></thead>
          <tbody>
            {data.items.map((b) => (
              <tr key={`${b.storeId}-${b.itemId}`}>
                <td className="font-semibold">{b.itemName}<p className="text-xs font-normal text-ink-muted">{b.sku}</p></td>
                <td>{b.storeName}</td>
                <td className="text-right tabular">{qty(b.quarantine)} {b.unitCode}</td>
                <td className="text-right tabular">{b.unitCost === null ? "—" : formatMoney(b.quarantine * b.unitCost)}</td>
                <td className="whitespace-nowrap text-right">
                  {operable.has(b.storeId) && can("store.quarantine.review") ? <button type="button" className="btn btn-secondary btn-sm" onClick={() => setReleasing(b)}>Release to stock</button> : null}
                  {operable.has(b.storeId) && can("store.writeoff.request") ? <button type="button" className="btn btn-ghost btn-sm" onClick={() => setWritingOff(b)}>Write off</button> : null}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {releasing ? <ReleaseModal balance={releasing} onClose={() => setReleasing(null)} onDone={() => { setReleasing(null); void load(); }} /> : null}
      {writingOff ? <WriteOffModal quarantine={writingOff} departments={departments} onClose={() => setWritingOff(null)} onDone={() => { setWritingOff(null); void load(); }} /> : null}
    </section>
  );
}

function ReleaseModal({ balance, onClose, onDone }: { balance: Balance; onClose: () => void; onDone: () => void }) {
  const { authenticatedFetch } = useStaffSession();
  const [quantity, setQuantity] = useState(String(balance.quarantine));
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function release() {
    setBusy(true);
    setError("");
    try {
      await authenticatedFetch((s) => releaseQuarantine(s, { storeId: balance.storeId, itemId: balance.itemId, quantity: Number(quantity), reason }));
      onDone();
    } catch (err) {
      setError(errorMessage(err, "Could not release the stock"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal open title={`Release ${balance.itemName}`} onClose={onClose}
      footer={(
        <>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onClose} disabled={busy}>Cancel</button>
          <button type="button" className="btn btn-primary btn-sm" onClick={() => void release()} disabled={busy || !reason.trim() || !(Number(quantity) > 0)}>{busy ? "Releasing…" : "Release"}</button>
        </>
      )}>
      <div className="grid gap-3">
        {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
        <Field label={`Quantity (${balance.unitCode})`}><input className="input" type="number" min="0" max={balance.quarantine} step="any" value={quantity} onChange={(e) => setQuantity(e.target.value)} /></Field>
        <Field label="Review outcome"><input className="input" value={reason} onChange={(e) => setReason(e.target.value)} placeholder="e.g. Cleaned and checked, fit for use" maxLength={500} /></Field>
      </div>
    </Modal>
  );
}
