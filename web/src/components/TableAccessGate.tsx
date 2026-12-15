"use client";

import { useRef, useState } from "react";
import { BrandMark } from "@/components/NavSidebar";
import { Icon } from "@/components/Icon";
import { Spinner } from "@/components/Spinner";
import { TableQrScanner } from "@/components/TableQrScanner";
import { useBrand } from "@/components/BrandProvider";
import { isValidGuestPhone } from "@/features/orders/guestContact";
import { TABLE_OCCUPIED_MESSAGE, tableAccessErrorMessage } from "@/features/tables/tableAccess";
import { verifyTableAccess } from "@/lib/apiClient";

/**
 * Shown instead of the table page when the scanned table already has a party: nothing about the table's orders is
 * loaded until the server accepts the phone number. The server compares the number with the open session; this screen
 * never sees the stored number.
 */
export function TableAccessGate({
  tableToken,
  tableNumber,
  initialPhone = "",
  initiallyDenied = false,
  occupied = true,
  initialError = "",
  onVerified,
}: {
  tableToken: string;
  tableNumber: string;
  initialPhone?: string;
  initiallyDenied?: boolean;
  /** False for a free table whose automatic check could not finish: the guest confirms their number to start. */
  occupied?: boolean;
  /** Why the guest is asked again (for example a failed automatic check), shown above Continue. */
  initialError?: string;
  onVerified: (phone: string) => void;
}) {
  const brand = useBrand();
  const [phone, setPhone] = useState(initialPhone);
  const [fieldError, setFieldError] = useState("");
  const [error, setError] = useState(initialError);
  const [denied, setDenied] = useState(initiallyDenied);
  const [busy, setBusy] = useState(false);
  // Set synchronously, so a second click or Enter before React re-renders never sends a second request.
  const submitting = useRef(false);
  const [scanning, setScanning] = useState(false);

  async function submit(event: React.FormEvent) {
    event.preventDefault();
    if (submitting.current) return;
    if (!isValidGuestPhone(phone)) {
      setFieldError("Enter your phone number, e.g. 024 123 4567");
      return;
    }
    submitting.current = true;
    setBusy(true);
    setError("");
    let verified = false;
    try {
      await verifyTableAccess(tableToken, phone.trim());
      verified = true;
    } catch (err) {
      const status = (err as { status?: number }).status;
      if (status === 403) {
        setDenied(true);
      } else if (status === 400) {
        setFieldError(tableAccessErrorMessage(err));
      } else {
        // network trouble, too many attempts, server error: the number stays; nothing is retried automatically
        setError(tableAccessErrorMessage(err));
      }
    } finally {
      submitting.current = false;
      setBusy(false);
    }
    if (verified) onVerified(phone.trim());
  }

  return (
    <main className="min-h-dvh bg-ivory pb-16">
      <header className="bg-espresso text-espresso-ink">
        <div className="mx-auto flex max-w-md items-center justify-between gap-3 px-4 pb-6 pt-5">
          <div className="flex items-center gap-3">
            <BrandMark size={40} />
            <p className="font-serif text-lg font-semibold leading-tight">{brand.name}</p>
          </div>
          <div className="rounded-xl bg-espresso-raised px-3.5 py-2 text-center">
            <p className="text-[10px] font-bold uppercase tracking-[0.16em] text-espresso-soft">Table</p>
            <p className="font-display text-2xl font-extrabold leading-none text-gold">{tableNumber}</p>
          </div>
        </div>
      </header>

      <div className="mx-auto mt-5 grid max-w-md gap-4 px-4">
        {denied ? (
          <section className="grid gap-4 rounded-2xl border border-line bg-surface p-5 text-center shadow-sm" aria-labelledby="occupied-title">
            <span className="mx-auto flex h-14 w-14 items-center justify-center rounded-full bg-danger-subtle text-danger-on" aria-hidden="true">
              <Icon name="table" size={28} />
            </span>
            <h1 id="occupied-title" className="font-display text-xl font-extrabold" role="alert">{TABLE_OCCUPIED_MESSAGE}</h1>
            <button type="button" className="btn btn-primary btn-lg" onClick={() => setScanning(true)}>
              <Icon name="qr" size={18} /> Scan another table
            </button>
            <button type="button" className="btn btn-ghost btn-sm" onClick={() => { setDenied(false); setPhone(""); }}>
              Try a different number
            </button>
          </section>
        ) : (
          <form className="grid gap-4 rounded-2xl border border-line bg-surface p-5 shadow-sm" onSubmit={submit} aria-labelledby="verify-title" noValidate>
            <div>
              <h1 id="verify-title" className="font-display text-xl font-extrabold">
                {occupied ? "This table is currently occupied." : `Welcome to table ${tableNumber}`}
              </h1>
              <p className="mt-1 text-sm text-ink-soft">
                {occupied
                  ? "If you are sitting here, enter the phone number your table ordered with to see your orders and keep ordering."
                  : "Confirm your phone number to see the menu and order."}
              </p>
            </div>
            <label className="field">
              <span className="field-label">Phone number</span>
              <input className="input" type="tel" inputMode="tel" autoComplete="tel" required placeholder="024 123 4567"
                value={phone} disabled={busy} aria-invalid={fieldError ? true : undefined}
                aria-describedby={fieldError ? "verify-phone-error" : undefined}
                onChange={(e) => { setPhone(e.target.value); setFieldError(""); }} />
              {fieldError ? <span id="verify-phone-error" className="field-error" role="alert">{fieldError}</span> : null}
            </label>
            {error ? <p className="alert alert-danger" role="alert"><Icon name="alert" size={18} className="mt-0.5 shrink-0" />{error}</p> : null}
            <button type="submit" className="btn btn-primary btn-lg" disabled={busy} aria-busy={busy || undefined}>
              {busy ? <Spinner size={18} /> : <Icon name="arrowRight" size={18} />} Continue
            </button>
            <button type="button" className="btn btn-ghost btn-sm" onClick={() => setScanning(true)}>
              <Icon name="qr" size={16} /> Scan another table
            </button>
          </form>
        )}
        {scanning ? <TableQrScanner onClose={() => setScanning(false)} /> : null}
      </div>
    </main>
  );
}
