import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, test, vi } from "vitest";

const session = { accessToken: "t", refreshToken: "r", expiresAtEpochMs: 0, user: { id: "u1", name: "Ivy", role: "STORE" } };

vi.mock("@/components/SessionProvider", () => ({
  useStaffSession: () => ({ session, authenticatedFetch: (run: (s: typeof session) => Promise<unknown>) => run(session) }),
}));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: React.ReactNode }) => <a href={href} {...rest}>{children}</a>,
}));
vi.mock("next/navigation", () => ({
  useParams: () => ({ id: "wb1" }),
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/store/waybills/wb1",
  useSearchParams: () => new URLSearchParams(),
}));

const settings = vi.hoisted(() => ({ getStoreSettings: vi.fn(), saveStoreSettings: vi.fn() }));
vi.mock("@/lib/settingsApi", async (importOriginal) => ({ ...(await importOriginal<typeof import("@/lib/settingsApi")>()), ...settings }));
const store = vi.hoisted(() => ({ getWaybill: vi.fn(), uploadSignedWaybill: vi.fn(), reviewSignedWaybill: vi.fn() }));
vi.mock("@/lib/storeApi", async (importOriginal) => ({ ...(await importOriginal<typeof import("@/lib/storeApi")>()), ...store }));

import WaybillPage from "@/app/(staff)/store/waybills/[id]/page";
import { routeByRole } from "@/features/auth/auth";
import { StoreSection } from "@/features/settings/OperationsSections";
import { hasStoreRequirement } from "@/features/store/StoreAccessContext";
import { navForRole, roleLabel } from "@/lib/navigation";
import type { StoreSettingsView } from "@/lib/settingsApi";
import type { StoreAccess, WaybillDocument } from "@/lib/storeApi";

const access = (permissions: string[]): StoreAccess => ({
  userId: "u1", name: "Ivy", role: "STORE", permissions, allBranches: false, branchIds: ["b1"],
  departmentId: null, departmentName: null, staffNumber: null, assignedStoreIds: [],
});
const storeItems = (permissions: string[]) => navForRole("STORE", undefined, (...c) => hasStoreRequirement(access(permissions), c))
  .find((g) => g.title === "Store")?.items.map((i) => i.href) ?? [];

describe("Store role", () => {
  test("givenStoreAccount_whenSigningIn_thenLandsOnTheStore", () => {
    expect(routeByRole("STORE")).toBe("/store");
    expect(roleLabel.STORE).toBe("Store officer");
  });

  test("givenReceivingOnlyAccount_whenBuildingNav_thenReceivingAndSuppliersButNoIssuing", () => {
    const items = storeItems(["store.view", "store.stock.receive", "store.receipt.create", "store.supplier.view", "store.supplier.manage"]);
    expect(items).toContain("/store/receiving");
    expect(items).toContain("/store/suppliers");
    expect(items).not.toContain("/store/setup");
    expect(items).not.toContain("/store/reports");
  });

  test("givenIssuingOnlyAccount_whenBuildingNav_thenNoGoodsReceivedOrSuppliers", () => {
    const items = storeItems(["store.view", "store.requisition.view_all", "store.issue", "store.waybill.view", "store.waybill.upload_signed"]);
    expect(items).toContain("/store/requisitions");
    expect(items).toContain("/store/waybills");
    expect(items).not.toContain("/store/receiving");
    expect(items).not.toContain("/store/suppliers");
  });

  test("givenStoreAccountWithNoGrants_whenBuildingNav_thenNothingFromTheStoreIsShown", () => {
    expect(storeItems([])).toEqual([]);
  });
});

function storeSettings(over: Partial<StoreSettingsView> = {}): StoreSettingsView {
  return {
    requisitionApprovalMode: "MANAGER", requireDepartmentEndorsement: false, allowSelfApproval: false, requireSignedWaybill: true,
    defaultReturnDays: 7, expiryWarningDays: 30, meta: { version: 4, updatedAt: "2026-12-01T10:00:00Z", updatedBy: "Ama" }, ...over,
  };
}

describe("Store settings", () => {
  beforeEach(() => {
    settings.getStoreSettings.mockReset();
    settings.saveStoreSettings.mockReset();
  });

  test("givenManager_whenChangingApprovalMode_thenAsksFirstAndSavesWithVersion", async () => {
    settings.getStoreSettings.mockResolvedValue(storeSettings());
    settings.saveStoreSettings.mockResolvedValue(storeSettings({ requisitionApprovalMode: "STORE", meta: { version: 5, updatedAt: null, updatedBy: "Ama" } }));
    render(<StoreSection canManage />);
    const select = await screen.findByLabelText(/Store requisition approval mode/);
    await userEvent.selectOptions(select, "STORE");
    expect(screen.getByText(/store officer with approval rights/i)).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Save changes" }));
    expect(await screen.findByText("Change how requisitions are approved?")).toBeTruthy();
    expect(screen.getByText(/already submitted keep the approval route/i)).toBeTruthy();
    expect(settings.saveStoreSettings).not.toHaveBeenCalled();
    await userEvent.click(screen.getByRole("button", { name: "Save" }));
    await waitFor(() => expect(settings.saveStoreSettings).toHaveBeenCalledWith(session, expect.objectContaining({
      requisitionApprovalMode: "STORE", requireSignedWaybill: true, version: 4,
    })));
  });

  test("givenViewOnly_whenOpened_thenControlsAreDisabled", async () => {
    settings.getStoreSettings.mockResolvedValue(storeSettings({ requisitionApprovalMode: "NONE" }));
    render(<StoreSection canManage={false} />);
    const select = await screen.findByLabelText(/Store requisition approval mode/);
    expect((select as HTMLSelectElement).disabled).toBe(true);
    expect((select as HTMLSelectElement).value).toBe("NONE");
  });
});

function waybill(over: Partial<WaybillDocument> = {}): WaybillDocument {
  return {
    id: "wb1", number: "WB-2026-000001", status: "PENDING_ACKNOWLEDGEMENT", product: "KENVO", venueName: "Restaurant", requisitionId: "r1",
    requisitionNo: "REQ-2026-000001", purpose: null, branchId: "b1", branchName: "Accra", storeId: "s1", storeCode: "CS", storeName: "Central",
    departmentId: "d1", departmentName: "Kitchen", issuedById: "u1", issuedByName: "Ivy Issuer", issuedByStaffNo: null, issuedAt: "2026-12-15T09:00:00Z",
    recipientId: "u2", recipientName: "Rita", recipientStaffNo: null, acknowledgedAt: null, acknowledgementMethod: null, contentHash: null,
    signedByName: null, signedAt: null, reversedByName: null, reversedAt: null, reversalReason: null, printCount: 0, lastPrintedAt: null,
    notes: null, lines: [], returnableLines: 0, nonReturnableLines: 1, valueIssued: 12, acknowledgementText: "I acknowledge receipt.",
    returnableNote: "", nonReturnableNote: "", kitchenSupplies: [],
    actions: { acknowledge: false, acknowledgeWithPin: false, reverse: false, viewSignature: false, uploadSignedCopy: true, reviewSignedCopy: false, completeWithException: false },
    version: 0, documentStatus: "AWAITING_SIGNED_COPY", completedByName: null, completedAt: null, completionException: null, signedCopies: [],
    ...over,
  };
}

describe("Signed waybill", () => {
  beforeEach(() => {
    store.getWaybill.mockReset();
    store.uploadSignedWaybill.mockReset();
    store.reviewSignedWaybill.mockReset();
  });

  test("givenAwaitingSignedCopy_whenUploading_thenSendsTheFileAndShowsItForChecking", async () => {
    store.getWaybill.mockResolvedValue(waybill());
    const uploaded = waybill({
      documentStatus: "SIGNED_COPY_UPLOADED", actions: { ...waybill().actions, uploadSignedCopy: false },
      signedCopies: [{
        id: "doc1", kind: "SIGNED_WAYBILL", fileName: "signed.pdf", contentType: "application/pdf", sizeBytes: 10, sha256: "x", status: "ACTIVE",
        uploadedById: "u1", uploadedByName: "Ivy Issuer", uploadedAt: "2026-12-15T10:00:00Z", reviewedByName: null, reviewedAt: null, reviewNote: null,
      }],
    });
    store.uploadSignedWaybill.mockResolvedValue(uploaded);
    render(<WaybillPage />);
    expect(await screen.findByText(/have the issuer and the receiver sign it/i)).toBeTruthy();
    const file = new File(["%PDF-1.4"], "signed.pdf", { type: "application/pdf" });
    await userEvent.upload(screen.getByLabelText(/Signed copy/), file);
    await userEvent.click(screen.getByRole("button", { name: /Upload/ }));
    await waitFor(() => expect(store.uploadSignedWaybill).toHaveBeenCalledWith(session, "wb1", file));
    expect(await screen.findByText(/waiting for a store officer to check it/i)).toBeTruthy();
    expect(screen.getByText("signed.pdf")).toBeTruthy();
    // the uploader is not offered the review
    expect(screen.queryByRole("button", { name: "Accept and complete" })).toBeNull();
  });

  test("givenReviewer_whenRejectingWithoutANote_thenRejectStaysDisabled", async () => {
    store.getWaybill.mockResolvedValue(waybill({
      documentStatus: "SIGNED_COPY_UPLOADED",
      actions: { ...waybill().actions, uploadSignedCopy: false, reviewSignedCopy: true },
      signedCopies: [{
        id: "doc1", kind: "SIGNED_WAYBILL", fileName: "signed.pdf", contentType: "application/pdf", sizeBytes: 10, sha256: "x", status: "ACTIVE",
        uploadedById: "u9", uploadedByName: "Other", uploadedAt: "2026-12-15T10:00:00Z", reviewedByName: null, reviewedAt: null, reviewNote: null,
      }],
    }));
    store.reviewSignedWaybill.mockResolvedValue(waybill({ documentStatus: "COMPLETED", actions: { ...waybill().actions, uploadSignedCopy: false } }));
    render(<WaybillPage />);
    const reject = await screen.findByRole("button", { name: "Reject copy" });
    expect((reject as HTMLButtonElement).disabled).toBe(true);
    await userEvent.click(screen.getByRole("button", { name: "Accept and complete" }));
    await waitFor(() => expect(store.reviewSignedWaybill).toHaveBeenCalledWith(session, "wb1", expect.objectContaining({ accept: true, version: 0 })));
  });
});
