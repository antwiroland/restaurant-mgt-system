"use client";

import { useEffect, useState } from "react";
import { Modal } from "@/components/Modal";
import { Spinner } from "@/components/Spinner";
import { useStaffSession } from "@/components/SessionProvider";
import { deletePosDraft, listPosDrafts, type PosDraftSummary } from "@/lib/apiClient";

function ago(iso: string) {
  const minutes = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 60000));
  if (minutes < 1) return "just now";
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.round(minutes / 60);
  return hours < 24 ? `${hours} h ago` : new Date(iso).toLocaleDateString();
}

/** Tickets parked on any till of this branch: resume one, or delete it. */
export function ParkedTickets({
  open,
  activeDraftId,
  onClose,
  onResume,
}: {
  open: boolean;
  activeDraftId?: string | null;
  onClose: () => void;
  onResume: (draft: PosDraftSummary) => void;
}) {
  const { authenticatedFetch } = useStaffSession();
  const [drafts, setDrafts] = useState<PosDraftSummary[] | null>(null);
  const [error, setError] = useState("");
  const [busyId, setBusyId] = useState<string | null>(null);

  useEffect(() => {
    if (!open) return;
    let active = true;
    authenticatedFetch((s) => listPosDrafts(s))
      .then((list) => {
        if (!active) return;
        setDrafts(list);
        setError("");
      })
      .catch((err) => {
        if (active) setError(err instanceof Error ? err.message : "Could not load parked tickets");
      });
    return () => {
      active = false;
    };
  }, [authenticatedFetch, open]);

  async function remove(draft: PosDraftSummary) {
    if (!window.confirm(`Delete the parked ticket "${draft.label}"? Its items are not kept anywhere else.`)) return;
    setBusyId(draft.id);
    try {
      await authenticatedFetch((s) => deletePosDraft(s, draft.id));
      setDrafts((current) => (current ?? []).filter((d) => d.id !== draft.id));
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not delete");
    } finally {
      setBusyId(null);
    }
  }

  return (
    <Modal open={open} title="Parked tickets" onClose={onClose}>
      {drafts === null && !error ? (
        <p className="flex items-center gap-2 text-sm text-ink-soft"><Spinner /> Loading…</p>
      ) : null}
      {drafts && drafts.length === 0 ? <p className="text-sm text-ink-soft">No parked tickets.</p> : null}
      {drafts && drafts.length > 0 ? (
        <ul className="grid gap-2">
          {drafts.map((draft) => (
            <li key={draft.id} className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-line p-3">
              <div className="min-w-0">
                <p className="font-semibold text-ink">
                  {draft.label}
                  {draft.id === activeDraftId ? <span className="ml-2 badge badge-neutral">open now</span> : null}
                </p>
                <p className="text-xs text-ink-muted">
                  {draft.itemCount} item{draft.itemCount === 1 ? "" : "s"} · {draft.createdByName ?? "Staff"} · {ago(draft.updatedAt)}
                </p>
              </div>
              <div className="flex gap-2">
                <button type="button" className="btn btn-ghost btn-sm text-danger-on" disabled={busyId === draft.id} onClick={() => void remove(draft)}>
                  Delete
                </button>
                <button type="button" className="btn btn-primary btn-sm" disabled={busyId === draft.id || draft.id === activeDraftId} onClick={() => onResume(draft)}>
                  Resume
                </button>
              </div>
            </li>
          ))}
        </ul>
      ) : null}
      {error ? <p className="alert alert-danger mt-3" role="alert">{error}</p> : null}
    </Modal>
  );
}
