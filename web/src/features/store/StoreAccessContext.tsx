"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";
import { useStaffSession } from "@/components/SessionProvider";
import { getStoreAccess, type StoreAccess } from "@/lib/storeApi";

type StoreAccessState = {
  access: StoreAccess | null;
  loading: boolean;
  /** True when the user holds at least one of the listed store permission codes. */
  can: (...anyOf: string[]) => boolean;
  refresh: () => Promise<void>;
};

const StoreAccessContext = createContext<StoreAccessState>({
  access: null,
  loading: false,
  can: () => false,
  refresh: async () => undefined,
});

export function hasStoreRequirement(access: StoreAccess | null, anyOf: string[]): boolean {
  if (!access) return false;
  return anyOf.some((code) => access.permissions.includes(code));
}

/**
 * Loads what the signed-in user may do in the store module. This only shapes the UI;
 * every store endpoint re-checks permission and branch scope on the server.
 */
export function StoreAccessProvider({ children }: { children: React.ReactNode }) {
  const { session, authenticatedFetch } = useStaffSession();
  const userId = session?.user.id;
  const role = session?.user.role;
  const [access, setAccess] = useState<StoreAccess | null>(null);
  const [loading, setLoading] = useState(false);

  const refresh = useCallback(async () => {
    if (!userId || role === "CUSTOMER" || role === "HR") {
      setAccess(null);
      return;
    }
    setLoading(true);
    try {
      setAccess(await authenticatedFetch((s) => getStoreAccess(s)));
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

  const value = useMemo<StoreAccessState>(
    () => ({ access, loading, can: (...anyOf: string[]) => hasStoreRequirement(access, anyOf), refresh }),
    [access, loading, refresh],
  );
  return <StoreAccessContext.Provider value={value}>{children}</StoreAccessContext.Provider>;
}

export function useStoreAccess(): StoreAccessState {
  return useContext(StoreAccessContext);
}
