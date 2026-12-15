"use client";

import Link from "next/link";
import type { ReactNode } from "react";
import { Icon } from "@/components/Icon";
import { Skeleton } from "@/components/Skeleton";
import { useKitchenAccess } from "./KitchenAccessContext";

/**
 * Shows the page only to users holding one of the kitchen permissions, so typing the address of a kitchen page does
 * not open it. The server refuses the page's data anyway; this keeps the screen honest about why.
 */
export function KitchenGuard({ anyOf, children, title = "Kitchen staff only" }: { anyOf: string[]; children: ReactNode; title?: string }) {
  const { access, loading, can } = useKitchenAccess();
  if (loading && !access) {
    return (
      <div className="grid gap-3 p-4" aria-busy="true">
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
        <p className="mt-2 text-sm text-ink-soft">
          Your account does not have kitchen access. Chefs and managers have it; an owner or admin can grant it to a cashier.
        </p>
        <Link href="/account" className="btn btn-secondary btn-md mt-6">Back to my account</Link>
      </section>
    );
  }
  return <>{children}</>;
}
