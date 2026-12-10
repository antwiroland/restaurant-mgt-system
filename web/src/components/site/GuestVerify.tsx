"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { useStaffSession } from "@/components/SessionProvider";
import { Spinner } from "@/components/Spinner";
import { checkoutWithOtp, requestOtp } from "@/lib/apiClient";

/**
 * Guest checkout without an app account: the customer proves their phone with an SMS code and is signed in
 * as the customer that owns it (a passwordless account is created on first use). Orders and reservations
 * then appear in the mobile app when they sign in there with the same number.
 */
export function GuestVerify({ title, hint, next }: { title: string; hint: string; next: string }) {
  const { adopt } = useStaffSession();
  const [name, setName] = useState("");
  const [phone, setPhone] = useState("");
  const [code, setCode] = useState("");
  const [stage, setStage] = useState<"details" | "code">("details");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [resendIn, setResendIn] = useState(0);

  useEffect(() => {
    if (resendIn <= 0) return;
    const timer = window.setTimeout(() => setResendIn((s) => s - 1), 1000);
    return () => window.clearTimeout(timer);
  }, [resendIn]);

  async function sendCode() {
    setError("");
    if (!name.trim()) return setError("Enter your name.");
    if (!phone.trim()) return setError("Enter your phone number.");
    setBusy(true);
    try {
      const result = await requestOtp(phone.trim(), "CHECKOUT");
      setStage("code");
      setResendIn(result.resendAfterSeconds);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not send the code");
    } finally {
      setBusy(false);
    }
  }

  async function verify() {
    setError("");
    if (!/^\d{4,8}$/.test(code.trim())) return setError("Enter the code from the SMS.");
    setBusy(true);
    try {
      adopt(await checkoutWithOtp(phone.trim(), code.trim(), name.trim()));
    } catch (err) {
      setError(err instanceof Error ? err.message : "That code did not work");
      setBusy(false);
    }
  }

  return (
    <section className="rounded-card border border-line bg-surface p-5" aria-labelledby="guest-verify">
      <h2 id="guest-verify" className="font-display text-lg font-bold">{title}</h2>
      <p className="mt-1 text-sm text-ink-soft">{hint}</p>

      {stage === "details" ? (
        <form className="mt-4 grid gap-3" onSubmit={(e) => { e.preventDefault(); void sendCode(); }}>
          <label className="field">
            <span className="field-label">Your name</span>
            <input className="input" autoComplete="name" maxLength={120} value={name} onChange={(e) => setName(e.target.value)} />
          </label>
          <label className="field">
            <span className="field-label">Phone number</span>
            <input className="input" type="tel" inputMode="tel" autoComplete="tel" maxLength={20} value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="024 000 0000" />
            <span className="field-hint">We text you a code to confirm it is yours. No password needed.</span>
          </label>
          {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
          <button type="submit" className="btn btn-primary btn-block" disabled={busy}>
            {busy ? <><Spinner /> Sending…</> : "Text me a code"}
          </button>
        </form>
      ) : (
        <form className="mt-4 grid gap-3" onSubmit={(e) => { e.preventDefault(); void verify(); }}>
          <label className="field">
            <span className="field-label">Code sent to {phone}</span>
            <input className="input tabular tracking-[0.3em]" inputMode="numeric" autoComplete="one-time-code" maxLength={8} value={code} onChange={(e) => setCode(e.target.value.replace(/\D/g, ""))} autoFocus />
          </label>
          {error ? <p className="alert alert-danger" role="alert">{error}</p> : null}
          <button type="submit" className="btn btn-primary btn-block" disabled={busy}>
            {busy ? <><Spinner /> Checking…</> : "Confirm and continue"}
          </button>
          <div className="flex items-center justify-between text-sm">
            <button type="button" className="font-semibold text-brand hover:underline" onClick={() => { setStage("details"); setCode(""); setError(""); }}>Change number</button>
            <button type="button" className="font-semibold text-brand hover:underline disabled:text-ink-muted disabled:no-underline" disabled={resendIn > 0 || busy} onClick={() => void sendCode()}>
              {resendIn > 0 ? `Resend in ${resendIn}s` : "Resend code"}
            </button>
          </div>
        </form>
      )}

      <p className="mt-4 border-t border-line-subtle pt-3 text-center text-sm text-ink-soft">
        Have an account? <Link href={`/my-account?next=${encodeURIComponent(next)}`} className="font-semibold text-brand hover:underline">Sign in with your password</Link>
      </p>
    </section>
  );
}
