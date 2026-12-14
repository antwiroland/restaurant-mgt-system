"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";
import { useStaffSession } from "@/components/SessionProvider";
import { getKitchenAccess, type KitchenAccess } from "@/lib/kitchenApi";

type KitchenAccessState = {
  access: KitchenAccess | null;
  loading: boolean;
  /** True when the user holds at least one of the listed kitchen permission codes. */
  can: (...anyOf: string[]) => boolean;
  refresh: () => Promise<void>;
};

const KitchenAccessContext = createContext<KitchenAccessState>({
  access: null,
  loading: false,
  can: () => false,
  refresh: async () => undefined,
});

export function hasKitchenRequirement(access: KitchenAccess | null, anyOf: string[]): boolean {
  if (!access) return false;
  return anyOf.some((code) => access.permissions.includes(code));
}

/**
 * Loads what the signed-in user may do in the kitchen. This only shapes the UI (menus, buttons, page guards);
 * every kitchen endpoint re-checks the permission on the server.
 */
export function KitchenAccessProvider({ children }: { children: React.ReactNode }) {
  const { session, authenticatedFetch } = useStaffSession();
  const userId = session?.user.id;
  const role = session?.user.role;
  const [access, setAccess] = useState<KitchenAccess | null>(null);
  const [loading, setLoading] = useState(true);

  const refresh = useCallback(async () => {
    if (!userId || role === "CUSTOMER" || role === "HR" || role === "RIDER") {
      setAccess(null);
      setLoading(false);
      return;
    }
    setLoading(true);
    try {
      setAccess(await authenticatedFetch((s) => getKitchenAccess(s)));
    } catch {
      setAccess(null);
    } finally {
      setLoading(false);
    }
    // reload only when the user changes, not on token refresh
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [userId, role]);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  const value = useMemo<KitchenAccessState>(
    () => ({ access, loading, can: (...anyOf: string[]) => hasKitchenRequirement(access, anyOf), refresh }),
    [access, loading, refresh],
  );
  return <KitchenAccessContext.Provider value={value}>{children}</KitchenAccessContext.Provider>;
}

export function useKitchenAccess(): KitchenAccessState {
  return useContext(KitchenAccessContext);
}
