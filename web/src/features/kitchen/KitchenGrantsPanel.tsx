"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import { useStaffSession } from "@/components/SessionProvider";
import { Skeleton } from "@/components/Skeleton";
import { Spinner } from "@/components/Spinner";
import { EmptyState, ErrorState } from "@/components/ui";
import {
  getKitchenGrants,
  getKitchenPermissions,
  saveKitchenGrants,
  type KitchenGrants,
  type KitchenPermissionView,
} from "@/lib/kitchenApi";

/**
 * Administrators decide which cashiers may also work the kitchen (for example at a small branch without a chef).
 * Chefs and managers hold every kitchen permission through their role, so they are not listed. Changes apply at once
 * and are audited on the server.
 */
export function KitchenGrantsPanel() {
  const { authenticatedFetch } = useStaffSession();
  // A token refresh changes authenticatedFetch; that must not reload the list and drop unsaved changes.
  const fetchRef = useRef(authenticatedFetch);
  useEffect(() => {
    fetchRef.current = authenticatedFetch;
  });
  const [catalogue, setCatalogue] = useState<KitchenPermissionView[] | null>(null);
  const [rows, setRows] = useState<KitchenGrants[] | null>(null);
  const [drafts, setDrafts] = useState<Record<string, string[]>>({});
  const [savingId, setSavingId] = useState<string | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [query, setQuery] = useState("");
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let live = true;
    Promise.all([fetchRef.current(getKitchenPermissions), fetchRef.current(getKitchenGrants)])
      .then(([permissions, grants]) => {
        if (!live) return;
        setCatalogue(permissions);
        setRows(grants);
        setDrafts(Object.fromEntries(grants.map((g) => [g.userId, g.grantedPermissions])));
        setError("");
      })
      .catch((err) => { if (live) setError(err instanceof Error ? err.message : "Could not load kitchen access"); });
    return () => { live = false; };
  }, [attempt]);

  const visible = useMemo(() => {
    const needle = query.trim().toLowerCase();
    return (rows ?? []).filter((r) => !needle || r.name.toLowerCase().includes(needle) || (r.branchName ?? "").toLowerCase().includes(needle));
  }, [rows, query]);

  function toggle(userId: string, code: string) {
    setNotice("");
    setDrafts((d) => {
      const current = d[userId] ?? [];
      return { ...d, [userId]: current.includes(code) ? current.filter((c) => c !== code) : [...current, code] };
    });
  }

  function changed(row: KitchenGrants) {
    const draft = [...(drafts[row.userId] ?? [])].sort().join(",");
    return draft !== [...row.grantedPermissions].sort().join(",");
  }

  async function save(row: KitchenGrants) {
    setSavingId(row.userId);
    setError("");
    try {
      const saved = await authenticatedFetch((s) => saveKitchenGrants(s, row.userId, drafts[row.userId] ?? []));
      setRows((rs) => (rs ?? []).map((r) => (r.userId === saved.userId ? saved : r)));
      setDrafts((d) => ({ ...d, [saved.userId]: saved.grantedPermissions }));
      setNotice(saved.grantedPermissions.length ? `Kitchen access saved for ${saved.name}.` : `${saved.name} no longer has kitchen access.`);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not save kitchen access");
    } finally {
      setSavingId(null);
    }
  }

  return (
    <section className="panel grid gap-3" aria-labelledby="kitchen-access-title">
      <div className="flex flex-wrap items-end justify-between gap-2">
        <div>
          <h2 id="kitchen-access-title" className="heading-md">Kitchen access for cashiers</h2>
          <p className="text-sm text-ink-soft">
            Cashiers cannot use the kitchen display or receive kitchen stock unless you allow it here. Chefs and managers already have kitchen access.
          </p>
        </div>
        <input className="input w-full sm:w-64" type="search" placeholder="Search cashiers" value={query} onChange={(e) => setQuery(e.target.value)} aria-label="Search cashiers" />
      </div>

      {notice ? <p className="alert alert-success" role="status">{notice}</p> : null}
      {error ? <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} /> : null}

      {rows === null || catalogue === null ? (
        error ? null : <div className="grid gap-2" aria-busy="true">{[0, 1].map((i) => <Skeleton key={i} className="h-12 w-full" />)}</div>
      ) : visible.length === 0 ? (
        <EmptyState compact icon="users" title={rows.length === 0 ? "No cashier accounts" : "No cashier matches"} description="Create cashier accounts above to grant them kitchen work." />
      ) : (
        <div className="max-h-[32rem] overflow-auto rounded-lg border border-line">
          <table className="w-full min-w-[760px] text-sm">
            <thead className="sticky top-0 z-[1] bg-surface text-left text-ink-soft">
              <tr>
                <th className="px-3 py-2 font-medium">Cashier</th>
                {catalogue.map((p) => (
                  <th key={p.code} className="px-2 py-2 text-center font-medium" title={p.description}>{shortLabel(p.code)}</th>
                ))}
                <th className="px-3 py-2" aria-label="Actions" />
              </tr>
            </thead>
            <tbody className="divide-y divide-line">
              {visible.map((row) => (
                <tr key={row.userId}>
                  <td className="px-3 py-2">
                    <span className="font-medium">{row.name}</span>
                    <span className="block text-xs text-ink-soft">{row.branchName ?? "All branches"}</span>
                  </td>
                  {catalogue.map((p) => (
                    <td key={p.code} className="px-2 py-2 text-center">
                      <input
                        type="checkbox"
                        className="h-4 w-4"
                        checked={(drafts[row.userId] ?? []).includes(p.code)}
                        onChange={() => toggle(row.userId, p.code)}
                        aria-label={`${p.description} for ${row.name}`}
                      />
                    </td>
                  ))}
                  <td className="px-3 py-2 text-right">
                    <button type="button" className="btn btn-primary btn-sm" disabled={!changed(row) || savingId === row.userId} onClick={() => void save(row)}>
                      {savingId === row.userId ? <Spinner className="text-current" size={14} /> : null} Save
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}

function shortLabel(code: string): string {
  switch (code) {
    case "kitchen.orders.view": return "See display";
    case "kitchen.orders.update": return "Start / ready";
    case "kitchen.display.manage": return "Tick items";
    case "kitchen.items.receive": return "Receive stock";
    case "kitchen.stock.view": return "View stock";
    default: return code;
  }
}
