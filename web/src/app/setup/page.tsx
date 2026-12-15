"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { BrandMark } from "@/components/NavSidebar";
import { Spinner } from "@/components/Spinner";
import { Icon } from "@/components/Icon";
import { useStaffSession } from "@/components/SessionProvider";
import { routeByRole } from "@/features/auth/auth";
import { SetupForm } from "@/features/setup/SetupForm";
import { completeSetup, getSetupStatus, type SetupPayload, type SetupStatus } from "@/lib/apiClient";

/** First-administrator setup. Only usable while the server reports that setup is required. */
export default function SetupPage() {
  const router = useRouter();
  const { login } = useStaffSession();
  const [status, setStatus] = useState<SetupStatus | null>(null);
  const [loadError, setLoadError] = useState("");

  useEffect(() => {
    let cancelled = false;
    getSetupStatus()
      .then((value) => { if (!cancelled) setStatus(value); })
      .catch((err) => { if (!cancelled) setLoadError(err instanceof Error ? err.message : "Could not reach the server"); });
    return () => { cancelled = true; };
  }, []);

  async function handleSubmit(token: string, payload: SetupPayload) {
    await completeSetup(token, payload);
    const session = await login(payload.admin.phone, payload.admin.password);
    // Setup always creates an ADMIN account
    router.replace(session.user.role === "CUSTOMER" ? "/" : routeByRole(session.user.role));
  }

  return (
    <main className="min-h-dvh bg-canvas px-5 py-10 sm:px-10">
      <div className="mx-auto w-full max-w-[640px]">
        <div className="mb-8 flex items-center gap-3">
          <BrandMark size={40} />
          <p className="kicker">Initial setup</p>
        </div>

        {loadError ? (
          <p className="alert alert-danger" role="alert"><Icon name="alert" size={18} className="mt-0.5 shrink-0" />{loadError}</p>
        ) : !status ? (
          <p className="flex items-center gap-2 text-sm text-ink-soft"><Spinner /> Checking setup…</p>
        ) : !status.setupRequired ? (
          <section className="card grid gap-3 p-6">
            <h1 className="heading-lg">{status.mode === "RECOVERY" ? "Recovery is not enabled" : "Setup is complete"}</h1>
            <p className="text-sm text-ink-soft">
              {status.mode === "RECOVERY"
                ? "No administrator is active. To recover, set SETUP_TOKEN on the server, restart it, and reload this page."
                : "This installation already has an administrator. Sign in, or ask an administrator for an account."}
            </p>
            <Link href="/login" className="btn btn-primary w-fit">Go to sign in</Link>
          </section>
        ) : (
          <section className="grid gap-6">
            <div>
              <h1 className="heading-lg">{status.mode === "RECOVERY" ? "Recover administrator access" : "Create the first administrator"}</h1>
              <p className="mt-2 text-sm text-ink-soft">
                {status.mode === "RECOVERY"
                  ? "No active administrator is left. Create a new one; the old accounts and all data are kept."
                  : "This account manages staff, branches and settings. Setup closes as soon as it is created."}
              </p>
            </div>
            <SetupForm status={status} onSubmit={handleSubmit} />
          </section>
        )}
      </div>
    </main>
  );
}
