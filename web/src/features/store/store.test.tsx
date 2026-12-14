import { render, screen } from "@testing-library/react";
import { describe, expect, test } from "vitest";
import { hasStoreRequirement } from "@/features/store/StoreAccessContext";
import { ClassBadge, StoreBadge } from "@/features/store/ui";
import { navForRole } from "@/lib/navigation";
import { qty, query, type StoreAccess } from "@/lib/storeApi";

const access = (permissions: string[]): StoreAccess => ({
  userId: "u1", name: "Kofi", role: "CASHIER", permissions, allBranches: false, branchIds: ["b1"],
  departmentId: null, departmentName: null, staffNumber: null, assignedStoreIds: [],
});
const storeItems = (groups: ReturnType<typeof navForRole>) => groups.find((g) => g.title === "Store")?.items.map((i) => i.href) ?? [];

describe("Store navigation", () => {
  test("givenNoStoreAccessLoaded_whenBuildingNav_thenStoreItemsHidden", () => {
    expect(storeItems(navForRole("MANAGER"))).toEqual([]);
  });

  test("givenDepartmentStaff_whenBuildingNav_thenOnlyRequestPagesShown", () => {
    const staff = access(["store.requisition.create"]);
    expect(storeItems(navForRole("CASHIER", undefined, (...c) => hasStoreRequirement(staff, c))))
      .toEqual(["/store/requisitions", "/store/waybills", "/store/returns"]);
  });

  test("givenStorekeeper_whenBuildingNav_thenStockPagesShownButNotSetup", () => {
    const keeper = access(["store.view", "store.issue", "store.return.process", "store.requisition.create"]);
    const items = storeItems(navForRole("CASHIER", undefined, (...c) => hasStoreRequirement(keeper, c)));
    expect(items).toContain("/store/items");
    expect(items).toContain("/store/movements");
    expect(items).not.toContain("/store/setup");
    expect(items).not.toContain("/store/reports");
  });

  test("givenReceivingPermission_whenBuildingNav_thenGoodsReceivedShown", () => {
    const receiver = access(["store.view", "store.stock.receive"]);
    expect(storeItems(navForRole("CASHIER", undefined, (...c) => hasStoreRequirement(receiver, c)))).toContain("/store/receiving");
    const staff = access(["store.requisition.create"]);
    expect(storeItems(navForRole("CASHIER", undefined, (...c) => hasStoreRequirement(staff, c)))).not.toContain("/store/receiving");
  });

  test("givenOperationsNav_whenBuilt_thenKitchenStockIsNamedApartFromStore", () => {
    const labels = navForRole("MANAGER", undefined, undefined, () => true).flatMap((g) => g.items).filter((i) => i.href === "/inventory").map((i) => i.label);
    expect(labels).toEqual(["Kitchen Stock & Recipes"]);
  });

  test("givenHrRole_whenBuildingNav_thenNoStoreSection", () => {
    expect(storeItems(navForRole("HR", () => true, () => true))).toEqual([]);
  });
});

describe("Store helpers", () => {
  test("givenEmptyValues_whenBuildingQuery_thenTheyAreOmitted", () => {
    expect(query({ a: "x", b: "", c: undefined, d: false, e: 0, f: true })).toBe("?a=x&e=0&f=true");
    expect(query({})).toBe("");
  });

  test("givenThreeDecimalQuantities_whenFormatting_thenTrailingZerosDropped", () => {
    expect(qty(2.5)).toBe("2.5");
    expect(qty(null)).toBe("—");
  });

  test("givenStatuses_whenRenderingBadges_thenReadableLabels", () => {
    render(<><StoreBadge status="PENDING_ACKNOWLEDGEMENT" /><StoreBadge status="OUT" /><ClassBadge value="RETURNABLE" overridden /></>);
    expect(screen.getByText("Pending acknowledgement")).toBeTruthy();
    expect(screen.getByText("Out of stock")).toBeTruthy();
    expect(screen.getByText("Returnable *")).toBeTruthy();
  });
});
