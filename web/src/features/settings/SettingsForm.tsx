"use client";

import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { ConfirmModal } from "@/components/ConfirmModal";
import { Icon } from "@/components/Icon";
import { Skeleton } from "@/components/Skeleton";
import { Spinner } from "@/components/Spinner";
import { ErrorState } from "@/components/ui";
import { useStaffSession } from "@/components/SessionProvider";
import { errorStatus, type StaffSession } from "@/lib/apiClient";
import type { Meta } from "@/lib/settingsApi";

export type FormContext<V> = { view: V; disabled: boolean };

type SettingsFormProps<V extends { meta: Meta }, D> = {
  /** Reload when this changes (e.g. the branch being edited). */
  loadKey?: string;
  load: (s: StaffSession) => Promise<V>;
  toDraft: (view: V) => D;
  save: (s: StaffSession, draft: D, view: V) => Promise<V>;
  canManage: boolean;
  /** Returns a message when the change needs confirming (sensitive), else null. */
  confirm?: (draft: D, view: V) => { title: string; message: string; danger?: boolean } | null;
  /** Client checks before saving; the server validates again. */
  validate?: (draft: D, view: V) => string | null;
  children: (draft: D, set: (patch: Partial<D>) => void, ctx: FormContext<V>) => ReactNode;
  /** Shown beside Save (e.g. "Send test email"); gets the current draft. */
  extraActions?: (draft: D, view: V) => ReactNode;
  saveLabel?: string;
  onSaved?: (view: V) => void;
  /** Called with every loaded or saved view. */
  onLoaded?: (view: V) => void;
};

/**
 * One settings form: loads the section, edits a draft, Reset puts back what is saved, Save sends it with the version
 * it was loaded at (a 409 means someone else saved in between). Sensitive changes ask for confirmation first.
 */
export function SettingsForm<V extends { meta: Meta }, D>({
  loadKey, load, toDraft, save, canManage, confirm, validate, children, extraActions, saveLabel = "Save changes", onSaved, onLoaded,
}: SettingsFormProps<V, D>) {
  const { authenticatedFetch } = useStaffSession();
  const [view, setView] = useState<V | null>(null);
  const [draft, setDraft] = useState<D | null>(null);
  const [error, setError] = useState("");
  const [saveError, setSaveError] = useState("");
  const [conflict, setConflict] = useState(false);
  const [saving, setSaving] = useState(false);
  const [saved, setSaved] = useState(false);
  const [pendingConfirm, setPendingConfirm] = useState<{ title: string; message: string; danger?: boolean } | null>(null);

  // The latest callbacks, read when loading: a token refresh changes authenticatedFetch, and that must not reload the
  // form and throw away unsaved edits. Only loadKey (e.g. the branch being edited) reloads.
  const latest = useRef({ authenticatedFetch, load, toDraft, onLoaded });
  useEffect(() => {
    latest.current = { authenticatedFetch, load, toDraft, onLoaded };
  });

  const reload = useCallback(async () => {
    setError("");
    setConflict(false);
    const { authenticatedFetch, load, toDraft, onLoaded } = latest.current;
    try {
      const v = await authenticatedFetch(load);
      setView(v);
      setDraft(toDraft(v));
      onLoaded?.(v);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not load these settings");
    }
    // loadKey is the only reason to reload (see latest above).
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [loadKey]);

  useEffect(() => {
    setView(null);
    setDraft(null);
    void reload();
  }, [reload]);

  const initial = useMemo(() => (view ? JSON.stringify(toDraft(view)) : ""), [view, toDraft]);
  const dirty = draft !== null && JSON.stringify(draft) !== initial;

  useEffect(() => {
    if (!dirty) return;
    const warn = (event: BeforeUnloadEvent) => event.preventDefault();
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [dirty]);

  if (error) return <ErrorState message={error} onRetry={() => void reload()} />;
  if (!view || draft === null) {
    return <div className="grid gap-3" aria-busy="true"><Skeleton className="h-32" /><Skeleton className="h-48" /></div>;
  }

  const set = (patch: Partial<D>) => {
    setSaved(false);
    setSaveError("");
    setDraft((current) => (current === null ? current : { ...current, ...patch }));
  };

  async function doSave() {
    if (!view || draft === null) return;
    setPendingConfirm(null);
    setSaving(true);
    setSaveError("");
    try {
      const next = await authenticatedFetch((s) => save(s, draft, view));
      setView(next);
      setDraft(toDraft(next));
      setSaved(true);
      onSaved?.(next);
      onLoaded?.(next);
    } catch (err) {
      if (errorStatus(err) === 409) setConflict(true);
      setSaveError(err instanceof Error ? err.message : "Could not save");
    } finally {
      setSaving(false);
    }
  }

  function submit(event: React.FormEvent) {
    event.preventDefault();
    if (!view || draft === null) return;
    const problem = validate?.(draft, view);
    if (problem) {
      setSaveError(problem);
      return;
    }
    const ask = confirm?.(draft, view);
    if (ask) setPendingConfirm(ask);
    else void doSave();
  }

  const disabled = !canManage || saving;
  const meta = view.meta;

  return (
    <form onSubmit={submit} className="grid gap-5" noValidate={false}>
      {!canManage ? (
        <p className="alert alert-info"><Icon name="info" size={18} className="mt-0.5 shrink-0" />You can view these settings; ask an administrator to change them.</p>
      ) : null}
      {children(draft, set, { view, disabled })}

      {saveError ? (
        <div className="alert alert-danger" role="alert">
          <Icon name="alert" size={18} className="mt-0.5 shrink-0" />
          <div className="grid gap-2">
            <span>{conflict ? "Someone else saved these settings while you were editing. Reload to see their changes, then make yours again." : saveError}</span>
            {conflict ? <button type="button" className="btn btn-secondary btn-sm w-fit" onClick={() => void reload()}>Reload</button> : null}
          </div>
        </div>
      ) : null}

      <div className="flex flex-wrap items-center justify-between gap-3 border-t border-line pt-4">
        <p className="text-sm text-ink-muted">
          {meta.updatedAt ? <>Last changed {new Date(meta.updatedAt).toLocaleString()}{meta.updatedBy ? ` by ${meta.updatedBy}` : ""}</> : "Not changed since setup"}
        </p>
        <div className="flex flex-wrap items-center gap-3">
          {saved && !dirty ? <span className="flex items-center gap-1.5 text-sm font-semibold text-success-on" role="status"><Icon name="checkCircle" size={18} /> Saved: in effect now</span> : null}
          {extraActions ? extraActions(draft, view) : null}
          {canManage ? (
            <>
              <button type="button" className="btn btn-secondary btn-md" disabled={!dirty || saving} onClick={() => { setDraft(toDraft(view)); setSaveError(""); }}>
                Reset
              </button>
              <button className="btn btn-primary btn-md" disabled={!dirty || saving}>{saving ? <Spinner /> : null} {saveLabel}</button>
            </>
          ) : null}
        </div>
      </div>

      <ConfirmModal
        open={pendingConfirm !== null}
        title={pendingConfirm?.title ?? ""}
        message={pendingConfirm?.message ?? ""}
        confirmLabel="Save"
        danger={pendingConfirm?.danger}
        busy={saving}
        onConfirm={() => void doSave()}
        onClose={() => setPendingConfirm(null)}
      />
    </form>
  );
}

// ---------------------------------------------------------------------------------------------- fields

export function Panel({ title, description, children }: { title: string; description?: ReactNode; children: ReactNode }) {
  return (
    <section className="panel grid gap-4">
      <div className="grid gap-1">
        <h2 className="heading-md">{title}</h2>
        {description ? <p className="text-sm text-ink-muted">{description}</p> : null}
      </div>
      {children}
    </section>
  );
}

export function Toggle({ label, hint, checked, onChange, disabled }: {
  label: string; hint?: ReactNode; checked: boolean; onChange: (value: boolean) => void; disabled?: boolean;
}) {
  return (
    <label className="flex items-start gap-3">
      <input type="checkbox" className="mt-1 h-4 w-4" checked={checked} disabled={disabled} onChange={(e) => onChange(e.target.checked)} />
      <span className="grid gap-0.5">
        <span className="font-semibold">{label}</span>
        {hint ? <span className="field-hint">{hint}</span> : null}
      </span>
    </label>
  );
}

export function NumberField({ label, hint, value, onChange, min, max, step, disabled, suffix }: {
  label: string; hint?: string; value: number | null; onChange: (value: number | null) => void; min?: number; max?: number;
  step?: number | "any"; disabled?: boolean; suffix?: string;
}) {
  return (
    <label className="field">
      <span className="field-label">{label}</span>
      <span className="flex items-center gap-2">
        <input
          className="input"
          type="number"
          inputMode="decimal"
          min={min}
          max={max}
          step={step}
          required
          disabled={disabled}
          value={value ?? ""}
          onChange={(e) => onChange(e.target.value === "" ? null : Number(e.target.value))}
        />
        {suffix ? <span className="text-sm text-ink-muted">{suffix}</span> : null}
      </span>
      {hint ? <span className="field-hint">{hint}</span> : null}
    </label>
  );
}

export function TextField({ label, hint, value, onChange, disabled, type = "text", required, maxLength, placeholder }: {
  label: string; hint?: string; value: string; onChange: (value: string) => void; disabled?: boolean; type?: string;
  required?: boolean; maxLength?: number; placeholder?: string;
}) {
  return (
    <label className="field">
      <span className="field-label">{label}</span>
      <input className="input" type={type} value={value} required={required} maxLength={maxLength} placeholder={placeholder}
        disabled={disabled} onChange={(e) => onChange(e.target.value)} />
      {hint ? <span className="field-hint">{hint}</span> : null}
    </label>
  );
}

export function SelectField<T extends string>({ label, hint, value, options, onChange, disabled }: {
  label: string; hint?: string; value: T; options: { value: T; label: string }[]; onChange: (value: T) => void; disabled?: boolean;
}) {
  return (
    <label className="field">
      <span className="field-label">{label}</span>
      <select className="input" value={value} disabled={disabled} onChange={(e) => onChange(e.target.value as T)}>
        {options.map((o) => <option key={o.value} value={o.value}>{o.label}</option>)}
      </select>
      {hint ? <span className="field-hint">{hint}</span> : null}
    </label>
  );
}

/**
 * A write-only secret: the saved value is never shown or sent back. Typing replaces it; "Remove" clears it on save.
 * Values are typed into a password field so they are not left on screen.
 */
export function SecretField({ label, hint, isSet, value, clear, onChange, onClear, disabled }: {
  label: string; hint?: string; isSet: boolean; value: string; clear: boolean; onChange: (value: string) => void;
  onClear: (clear: boolean) => void; disabled?: boolean;
}) {
  return (
    <div className="field">
      <span className="field-label flex items-center gap-2">
        {label}
        <span className={`badge ${isSet && !clear ? "badge-success" : "badge-neutral"}`}>{clear ? "Will be removed" : isSet ? "Saved" : "Not set"}</span>
      </span>
      <input
        className="input"
        type="password"
        autoComplete="new-password"
        aria-label={label}
        placeholder={isSet ? "Saved: type a new value to replace it" : "Not set"}
        value={value}
        disabled={disabled || clear}
        onChange={(e) => onChange(e.target.value)}
      />
      {isSet && !disabled ? (
        <label className="flex items-center gap-2 text-sm">
          <input type="checkbox" checked={clear} onChange={(e) => onClear(e.target.checked)} /> Remove the saved value
        </label>
      ) : null}
      {hint ? <span className="field-hint">{hint}</span> : null}
    </div>
  );
}

export function OutcomeNote({ outcome }: { outcome: { ok: boolean; message: string } | null }) {
  if (!outcome) return null;
  return (
    <p className={`alert ${outcome.ok ? "alert-success" : "alert-danger"}`} role="status">
      <Icon name={outcome.ok ? "checkCircle" : "alert"} size={18} className="mt-0.5 shrink-0" />{outcome.message}
    </p>
  );
}
