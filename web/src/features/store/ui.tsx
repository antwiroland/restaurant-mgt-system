"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useCallback, useEffect, useRef, useState, type ReactNode } from "react";
import { Icon } from "@/components/Icon";
import { Skeleton } from "@/components/Skeleton";
import { humanize } from "@/components/ui";
import { useStoreAccess } from "@/features/store/StoreAccessContext";
import type { Classification, ObligationStatus, RequisitionStatus, StockStatus, WaybillStatus, WriteOffStatus } from "@/lib/storeApi";

export { Detail, Field, Pager, errorMessage, formatDate, formatDateTime, todayIso } from "@/features/hr/ui";

/** Renders children only for users holding one of the store permissions; otherwise explains why. */
export function StoreGuard({ anyOf, children, title = "Store access required" }: { anyOf: string[]; children: ReactNode; title?: string }) {
  const { access, loading, can } = useStoreAccess();
  if (loading && !access) {
    return (
      <div className="grid gap-3" aria-busy="true">
        <Skeleton className="h-10 w-64" />
        <Skeleton className="h-64 w-full" />
      </div>
    );
  }
  if (!can(...anyOf)) {
    return (
      <section className="panel mx-auto mt-10 max-w-lg p-8 text-center">
        <span className="mx-auto grid h-12 w-12 place-items-center rounded-full bg-muted text-ink-soft"><Icon name="shield" /></span>
        <h1 className="heading-md mt-4">{title}</h1>
        <p className="mt-2 text-sm text-ink-soft">Your account does not have permission for this page. An owner or admin can grant store permissions.</p>
        <Link href="/account" className="btn btn-secondary btn-md mt-6">Back to my account</Link>
      </section>
    );
  }
  return <>{children}</>;
}

const tones: Record<string, string> = {
  DRAFT: "badge-neutral",
  SUBMITTED: "badge-info",
  PENDING_APPROVAL: "badge-pending",
  APPROVED: "badge-confirmed",
  PARTIALLY_ISSUED: "badge-warning",
  ISSUED: "badge-success",
  REJECTED: "badge-danger",
  CANCELLED: "badge-cancelled",
  PENDING_ACKNOWLEDGEMENT: "badge-pending",
  ACKNOWLEDGED: "badge-success",
  REVERSED: "badge-danger",
  OUTSTANDING: "badge-warning",
  PARTIALLY_RETURNED: "badge-info",
  FULLY_RETURNED: "badge-success",
  CLOSED_WITH_WRITE_OFF: "badge-neutral",
  CONFIRMED: "badge-success",
  COMPLETED: "badge-success",
  NOT_REQUIRED: "badge-neutral",
  AWAITING_SIGNED_COPY: "badge-warning",
  SIGNED_COPY_UPLOADED: "badge-info",
  OK: "badge-success",
  LOW: "badge-warning",
  OUT: "badge-danger",
};

export function StoreBadge({ status }: { status: RequisitionStatus | WaybillStatus | ObligationStatus | WriteOffStatus | StockStatus | string }) {
  const label = status === "OK" ? "In stock" : status === "LOW" ? "Low" : status === "OUT" ? "Out of stock"
    : status === "DRAFT" ? "Awaiting confirmation" : status === "AWAITING_SIGNED_COPY" ? "Awaiting signed waybill" : humanize(status);
  return <span className={`badge badge-dot ${tones[status] ?? "badge-neutral"}`}>{label}</span>;
}

export function ClassBadge({ value, overridden }: { value: Classification; overridden?: boolean }) {
  return (
    <span className={`badge ${value === "RETURNABLE" ? "badge-warning" : "badge-neutral"}`} title={overridden ? "Classification changed for this requisition" : undefined}>
      {value === "RETURNABLE" ? "Returnable" : "Non-returnable"}{overridden ? " *" : ""}
    </span>
  );
}

export function TableSkeleton({ rows = 6 }: { rows?: number }) {
  return <div className="grid gap-2" aria-busy="true">{Array.from({ length: rows }, (_, i) => <Skeleton key={i} className="h-11 w-full" />)}</div>;
}

/** Debounced copy of a text value for search boxes. */
export function useDebounced<T>(value: T, delay = 300): T {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const t = setTimeout(() => setDebounced(value), delay);
    return () => clearTimeout(t);
  }, [value, delay]);
  return debounced;
}

export function SearchBox({ value, onChange, placeholder }: { value: string; onChange: (v: string) => void; placeholder: string }) {
  return (
    <label className="relative">
      <span className="sr-only">{placeholder}</span>
      <Icon name="search" size={16} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-ink-muted" />
      <input className="input pl-9" placeholder={placeholder} value={value} onChange={(e) => onChange(e.target.value)} />
    </label>
  );
}

/** Store module sub-navigation shown at the top of each store page. */
export function StoreTabs() {
  const { can } = useStoreAccess();
  const pathname = usePathname();
  const links: { href: string; label: string; show: boolean }[] = [
    { href: "/store", label: "Dashboard", show: can("store.view", "store.reports.view", "store.audit.view") },
    { href: "/store/items", label: "Items & stock", show: can("store.view") },
    { href: "/store/receiving", label: "Goods received", show: can("store.stock.receive", "store.receipt.create", "store.audit.view") },
    { href: "/store/suppliers", label: "Suppliers", show: can("store.supplier.view", "store.supplier.manage", "store.stock.receive", "store.receipt.create", "store.reports.view") },
    { href: "/store/requisitions", label: "Requisitions", show: true },
    { href: "/store/waybills", label: "Waybills", show: true },
    { href: "/store/returns", label: "Returns", show: true },
    { href: "/store/movements", label: "Ledger", show: can("store.view", "store.audit.view") },
    { href: "/store/reports", label: "Reports", show: can("store.reports.view", "store.audit.view") },
    { href: "/store/setup", label: "Setup", show: can("store.settings.manage") },
  ];
  return (
    <nav className="segmented flex-wrap" aria-label="Store sections">
      {links.filter((l) => l.show).map((l) => {
        const active = l.href === "/store" ? pathname === "/store" : pathname === l.href || pathname.startsWith(`${l.href}/`);
        return <Link key={l.href} href={l.href} aria-current={active ? "page" : undefined}>{l.label}</Link>;
      })}
    </nav>
  );
}

/**
 * Captures a handwritten signature with mouse, pen or finger. Produces a PNG data URL; the server re-renders it,
 * checks it is not blank and stores it with the waybill.
 */
export function SignaturePad({ onChange, disabled = false }: { onChange: (dataUrl: string | null) => void; disabled?: boolean }) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const drawing = useRef(false);
  const inked = useRef(0);
  const last = useRef<{ x: number; y: number } | null>(null);
  const [empty, setEmpty] = useState(true);

  const setup = useCallback(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ratio = Math.max(1, Math.min(2, window.devicePixelRatio || 1));
    const rect = canvas.getBoundingClientRect();
    canvas.width = Math.round(rect.width * ratio);
    canvas.height = Math.round(rect.height * ratio);
    const ctx = canvas.getContext("2d");
    if (!ctx) return;
    ctx.scale(ratio, ratio);
    ctx.fillStyle = "#ffffff";
    ctx.fillRect(0, 0, rect.width, rect.height);
    ctx.lineWidth = 2.4;
    ctx.lineCap = "round";
    ctx.lineJoin = "round";
    ctx.strokeStyle = "#111827";
  }, []);

  useEffect(() => {
    setup();
  }, [setup]);

  function point(e: React.PointerEvent<HTMLCanvasElement>) {
    const rect = e.currentTarget.getBoundingClientRect();
    return { x: e.clientX - rect.left, y: e.clientY - rect.top };
  }

  function down(e: React.PointerEvent<HTMLCanvasElement>) {
    if (disabled) return;
    e.currentTarget.setPointerCapture(e.pointerId);
    drawing.current = true;
    last.current = point(e);
  }

  function move(e: React.PointerEvent<HTMLCanvasElement>) {
    if (!drawing.current || !last.current) return;
    const ctx = canvasRef.current?.getContext("2d");
    if (!ctx) return;
    const p = point(e);
    ctx.beginPath();
    ctx.moveTo(last.current.x, last.current.y);
    ctx.lineTo(p.x, p.y);
    ctx.stroke();
    inked.current += Math.hypot(p.x - last.current.x, p.y - last.current.y);
    last.current = p;
  }

  function up() {
    if (!drawing.current) return;
    drawing.current = false;
    last.current = null;
    if (inked.current > 30 && canvasRef.current) {
      setEmpty(false);
      onChange(canvasRef.current.toDataURL("image/png"));
    }
  }

  function clear() {
    inked.current = 0;
    setEmpty(true);
    onChange(null);
    setup();
  }

  return (
    <div className="grid gap-2">
      <canvas
        ref={canvasRef}
        className={`h-40 w-full touch-none rounded-lg border-2 border-dashed ${empty ? "border-line-strong" : "border-brand"} bg-white ${disabled ? "opacity-60" : "cursor-crosshair"}`}
        onPointerDown={down}
        onPointerMove={move}
        onPointerUp={up}
        onPointerLeave={up}
        aria-label="Signature area: sign with your finger, pen or mouse"
        role="img"
      />
      <div className="flex items-center justify-between text-xs text-ink-muted">
        <span>{empty ? "Sign inside the box" : "Signature captured"}</span>
        <button type="button" className="btn btn-ghost btn-sm" onClick={clear} disabled={disabled}>
          <Icon name="refresh" size={14} /> Clear
        </button>
      </div>
    </div>
  );
}
