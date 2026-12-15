import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, test, vi } from "vitest";

const session = { accessToken: "t", refreshToken: "r", expiresAtEpochMs: 0, user: { id: "u", name: "Admin", role: "ADMIN" } };
const kitchen = vi.hoisted(() => ({ permissions: [] as string[], loading: false }));

vi.mock("@/components/SessionProvider", () => ({
  useStaffSession: () => ({ session, authenticatedFetch: (run: (s: typeof session) => Promise<unknown>) => run(session) }),
}));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: React.ReactNode }) => <a href={href} {...rest}>{children}</a>,
}));
vi.mock("./KitchenAccessContext", () => ({
  useKitchenAccess: () => ({
    access: { role: "CHEF", permissions: kitchen.permissions },
    loading: kitchen.loading,
    refresh: vi.fn(),
    can: (...anyOf: string[]) => anyOf.some((p) => kitchen.permissions.includes(p)),
  }),
}));

const api = vi.hoisted(() => ({
  getKitchenPermissions: vi.fn(),
  getKitchenGrants: vi.fn(),
  saveKitchenGrants: vi.fn(),
  getKitchenReceipts: vi.fn(),
}));
vi.mock("@/lib/kitchenApi", async (importOriginal) => ({ ...(await importOriginal<typeof import("@/lib/kitchenApi")>()), ...api }));

import { routeByRole } from "@/features/auth/auth";
import { bottomNavForRole, navForRole } from "@/lib/navigation";
import { KITCHEN } from "@/lib/kitchenApi";
import { KitchenGrantsPanel } from "./KitchenGrantsPanel";
import { KitchenGuard } from "./KitchenGuard";
import { KitchenReceiptsPanel } from "./KitchenReceiptsPanel";

const hrefs = (role: Parameters<typeof navForRole>[0], kitchenPerms: string[]) =>
  navForRole(role, () => false, () => false, (...c) => c.some((p) => kitchenPerms.includes(p))).flatMap((g) => g.items.map((i) => i.href));

beforeEach(() => {
  vi.clearAllMocks();
  kitchen.permissions = [];
  kitchen.loading = false;
});

describe("kitchen navigation", () => {
  test("a chef gets the kitchen and self-service, but no till, money or admin", () => {
    const chef = hrefs("CHEF", Object.values(KITCHEN));
    expect(chef).toEqual(expect.arrayContaining(["/kds", "/inventory", "/schedule", "/account"]));
    for (const href of ["/pos", "/orders", "/payments", "/dashboard", "/users", "/menu", "/admin"]) expect(chef).not.toContain(href);
    expect(routeByRole("CHEF")).toBe("/kds");
    expect(bottomNavForRole("CHEF").map((i) => i.href)).toContain("/kds");
  });

  test("a cashier sees no kitchen links unless an admin granted them", () => {
    expect(hrefs("CASHIER", [])).not.toContain("/kds");
    expect(hrefs("CASHIER", [])).not.toContain("/inventory");
    expect(bottomNavForRole("CASHIER").map((i) => i.href)).not.toContain("/kds");
    expect(hrefs("CASHIER", [KITCHEN.VIEW_ORDERS])).toContain("/kds");
    expect(hrefs("CASHIER", [KITCHEN.VIEW_ORDERS])).not.toContain("/inventory");
  });
});

describe("kitchen guard", () => {
  test("typing a kitchen address without the permission shows why instead of the page", () => {
    render(<KitchenGuard anyOf={[KITCHEN.VIEW_ORDERS]}><p>tickets</p></KitchenGuard>);
    expect(screen.getByText("Kitchen staff only")).toBeInTheDocument();
    expect(screen.queryByText("tickets")).not.toBeInTheDocument();
  });

  test("kitchen staff see the page", () => {
    kitchen.permissions = [KITCHEN.VIEW_ORDERS];
    render(<KitchenGuard anyOf={[KITCHEN.VIEW_ORDERS]}><p>tickets</p></KitchenGuard>);
    expect(screen.getByText("tickets")).toBeInTheDocument();
  });
});

describe("granting kitchen work", () => {
  const permissions = Object.values(KITCHEN).map((code) => ({ code, description: code, chefDefault: true, managerDefault: true }));

  test("an admin ticks permissions for one cashier and saves only that row", async () => {
    api.getKitchenPermissions.mockResolvedValue(permissions);
    api.getKitchenGrants.mockResolvedValue([
      { userId: "c1", name: "Esi Cashier", role: "CASHIER", branchName: "Osu", grantedPermissions: [] },
      { userId: "c2", name: "Kofi Cashier", role: "CASHIER", branchName: null, grantedPermissions: [KITCHEN.VIEW_ORDERS] },
    ]);
    api.saveKitchenGrants.mockResolvedValue({ userId: "c1", name: "Esi Cashier", role: "CASHIER", branchName: "Osu", grantedPermissions: [KITCHEN.VIEW_ORDERS] });
    const user = userEvent.setup();
    render(<KitchenGrantsPanel />);

    const row = (await screen.findByText("Esi Cashier")).closest("tr")!;
    const save = within(row).getByRole("button", { name: /save/i });
    expect(save).toBeDisabled();
    await user.click(within(row).getByRole("checkbox", { name: `${KITCHEN.VIEW_ORDERS} for Esi Cashier` }));
    expect(save).toBeEnabled();
    await user.click(save);
    await waitFor(() => expect(api.saveKitchenGrants).toHaveBeenCalledWith(session, "c1", [KITCHEN.VIEW_ORDERS]));
    expect(await screen.findByText("Kitchen access saved for Esi Cashier.")).toBeInTheDocument();
  });

  test("search narrows the cashiers listed", async () => {
    api.getKitchenPermissions.mockResolvedValue(permissions);
    api.getKitchenGrants.mockResolvedValue([
      { userId: "c1", name: "Esi Cashier", role: "CASHIER", branchName: "Osu", grantedPermissions: [] },
      { userId: "c2", name: "Kofi Cashier", role: "CASHIER", branchName: "Legon", grantedPermissions: [] },
    ]);
    const user = userEvent.setup();
    render(<KitchenGrantsPanel />);
    await screen.findByText("Esi Cashier");
    await user.type(screen.getByRole("searchbox", { name: "Search cashiers" }), "legon");
    expect(screen.queryByText("Esi Cashier")).not.toBeInTheDocument();
    expect(screen.getByText("Kofi Cashier")).toBeInTheDocument();
  });
});

describe("kitchen receipts", () => {
  test("lists what arrived and where it came from", async () => {
    api.getKitchenReceipts.mockResolvedValue([
      { ingredientId: "i1", ingredientName: "Rice", unit: "g",
        movement: { id: "m1", changeQuantity: "3000", balanceAfter: "3000", reason: "FROM_STORE", createdAt: "2026-12-14T10:00:00Z", referenceNo: "WB-0001", branchName: "Osu" } },
      { ingredientId: "i2", ingredientName: "Oil", unit: "ml",
        movement: { id: "m2", changeQuantity: "500", balanceAfter: "800", reason: "RESTOCK", createdAt: "2026-12-14T09:00:00Z", supplier: "Market", branchName: "Osu" } },
    ]);
    render(<KitchenReceiptsPanel branchId="b1" />);
    expect(await screen.findByText("Waybill WB-0001")).toBeInTheDocument();
    expect(screen.getByText("Delivery · Market")).toBeInTheDocument();
    expect(screen.getByText("3000 g")).toBeInTheDocument();
    expect(api.getKitchenReceipts.mock.calls[0][1]).toMatchObject({ branchId: "b1" });
  });

  test("an empty period says so", async () => {
    api.getKitchenReceipts.mockResolvedValue([]);
    render(<KitchenReceiptsPanel />);
    expect(await screen.findByText("Nothing received in this period")).toBeInTheDocument();
  });
});
