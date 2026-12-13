import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, test, vi } from "vitest";

const session = { accessToken: "t", refreshToken: "r", expiresAtEpochMs: 0, user: { id: "u", name: "Approver", role: "MANAGER" } };
const perms = vi.hoisted(() => ({ list: [] as string[] }));

vi.mock("@/components/SessionProvider", () => ({
  useStaffSession: () => ({ session, authenticatedFetch: (run: (s: typeof session) => Promise<unknown>) => run(session) }),
}));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: React.ReactNode }) => <a href={href} {...rest}>{children}</a>,
}));
vi.mock("next/navigation", () => ({ useParams: () => ({ id: "b1" }), useRouter: () => ({ push: vi.fn() }), usePathname: () => "/hr/payroll/payouts/b1" }));
vi.mock("@/features/hr/HrAccessContext", () => ({
  useHrAccess: () => ({ access: {}, loading: false, refresh: vi.fn(), can: (...anyOf: string[]) => anyOf.some((p) => perms.list.includes(p)) }),
}));
vi.mock("@/features/hr/ui", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/features/hr/ui")>()),
  HrGuard: ({ children }: { children: React.ReactNode }) => <>{children}</>,
}));

const api = vi.hoisted(() => ({
  getPayoutBatch: vi.fn(),
  getPayoutBatches: vi.fn(),
  getPayoutProvider: vi.fn(),
  createPayoutBatch: vi.fn(),
  approvePayoutBatch: vi.fn(),
  sendPayoutBatch: vi.fn(),
  retryPayout: vi.fn(),
  cancelPayout: vi.fn(),
  checkPayout: vi.fn(),
}));
vi.mock("@/lib/payoutsApi", async (importOriginal) => ({ ...(await importOriginal<typeof import("@/lib/payoutsApi")>()), ...api }));

import PayoutBatchPage from "@/app/(staff)/hr/payroll/payouts/[id]/page";
import { PayoutBatchesPanel } from "@/features/hr/payroll/payouts/PayoutBatchesPanel";
import { itemActions, totalMatches, type BatchDetail, type PayoutItem } from "@/lib/payoutsApi";

function item(over: Partial<PayoutItem> = {}): PayoutItem {
  return {
    id: "i1", batchId: "b1", payslipId: "p1", employeeId: "e1", employeeName: "Kwesi Chef", employeeNumber: "EMP-1", amount: 2500.5,
    method: "BANK", destination: "GCB Bank ****0123", status: "QUEUED", statusUnknown: false, attempt: 1, reference: "prl-abc-1", events: [], ...over,
  };
}

function batch(status: BatchDetail["summary"]["status"], items: PayoutItem[], configured = true): BatchDetail {
  return {
    summary: {
      id: "b1", batchNumber: "PB-202611-0001", runId: "r1", runNumber: "PR-2026-11", branchName: "Accra", status, provider: "paystack", currency: "GHS",
      total: 2500.5, paid: 0, payments: items.length, byStatus: {}, unconfirmed: items.filter((i) => i.statusUnknown).length,
      createdBy: "Clerk", createdAt: "2026-12-01T09:00:00Z",
    },
    items, provider: "paystack", providerConfigured: configured, providerMessage: configured ? null : "No payout provider is configured.",
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  perms.list = [];
});

describe("payout rules", () => {
  test("the approver's typed total must match to the cent", () => {
    expect(totalMatches("2500.50", 2500.5)).toBe(true);
    expect(totalMatches("GHS 2,500.5", 2500.5)).toBe(true);
    expect(totalMatches("2500.49", 2500.5)).toBe(false);
    expect(totalMatches("", 2500.5)).toBe(false);
    expect(totalMatches("2500.505", 2500.5)).toBe(false);
  });

  test("retry is offered only for failed, reversed or unconfirmed payments", () => {
    expect(itemActions(item({ status: "FAILED" }), true)).toMatchObject({ retry: true, takeOut: true });
    expect(itemActions(item({ status: "PROCESSING", statusUnknown: true }), true)).toMatchObject({ retry: true, takeOut: false, check: true });
    expect(itemActions(item({ status: "PROCESSING" }), true)).toMatchObject({ retry: false, check: true });
    expect(itemActions(item({ status: "SUCCESSFUL" }), true)).toMatchObject({ retry: false, takeOut: false });
    expect(itemActions(item({ status: "QUEUED" }), false)).toMatchObject({ retry: false, check: false });
  });
});

describe("payout batch page", () => {
  test("an approver must type the exact total before approving", async () => {
    perms.list = ["hr.payroll.approve"];
    api.getPayoutBatch.mockResolvedValue(batch("PENDING_APPROVAL", [item()]));
    api.approvePayoutBatch.mockResolvedValue(batch("APPROVED", [item()]));
    const user = userEvent.setup();
    render(<PayoutBatchPage />);

    await user.click(await screen.findByRole("button", { name: "Approve" }));
    const dialog = screen.getByRole("dialog");
    const confirm = within(dialog).getByRole("button", { name: "Approve" });
    expect(confirm).toBeDisabled();
    await user.type(within(dialog).getByLabelText("Total"), "2500.40");
    expect(confirm).toBeDisabled();
    await user.clear(within(dialog).getByLabelText("Total"));
    await user.type(within(dialog).getByLabelText("Total"), "2500.50");
    await user.click(confirm);

    expect(api.approvePayoutBatch).toHaveBeenCalledWith(session, "b1", 2500.5, undefined);
    expect(await screen.findByText("Approved. It can now be sent.")).toBeInTheDocument();
  });

  test("without a provider the batch cannot be sent and the reason is shown", async () => {
    perms.list = ["hr.payroll.pay"];
    api.getPayoutBatch.mockResolvedValue(batch("APPROVED", [item()], false));
    render(<PayoutBatchPage />);

    expect(await screen.findByText("No payout provider is configured.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Send payments/ })).toBeDisabled();
  });

  test("an unconfirmed payment is retried only through the check-first retry", async () => {
    perms.list = ["hr.payroll.pay"];
    const unknown = item({ status: "PROCESSING", statusUnknown: true, sentAt: "2026-12-01T10:00:00Z" });
    api.getPayoutBatch.mockResolvedValue(batch("PROCESSING", [unknown]));
    api.retryPayout.mockResolvedValue({ ...unknown, status: "SUCCESSFUL", statusUnknown: false });
    const user = userEvent.setup();
    render(<PayoutBatchPage />);

    expect(await screen.findByText("Outcome not confirmed")).toBeInTheDocument();
    expect(screen.getByText(/never resent before that check/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Retry" }));
    await waitFor(() => expect(api.retryPayout).toHaveBeenCalledWith(session, "i1"));
    expect(api.getPayoutBatch).toHaveBeenCalledTimes(2); // reloaded after the retry
  });

  test("a failed payment is taken out only with a reason", async () => {
    perms.list = ["hr.payroll.pay"];
    const failed = item({ status: "FAILED", failureReason: "Account number is invalid" });
    api.getPayoutBatch.mockResolvedValue(batch("FAILED", [failed]));
    api.cancelPayout.mockResolvedValue({ ...failed, status: "CANCELLED" });
    const user = userEvent.setup();
    render(<PayoutBatchPage />);

    expect(await screen.findByText("Account number is invalid")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Take out" }));
    const dialog = screen.getByRole("dialog");
    expect(within(dialog).getByRole("button", { name: "Take out" })).toBeDisabled();
    await user.type(within(dialog).getByLabelText("Reason"), "Paid in cash");
    await user.click(within(dialog).getByRole("button", { name: "Take out" }));
    expect(api.cancelPayout).toHaveBeenCalledWith(session, "i1", "Paid in cash");
  });
});

describe("payout batches panel", () => {
  test("preparing a payout lists who was left out and why", async () => {
    perms.list = ["hr.payroll.pay"];
    api.getPayoutBatches.mockResolvedValueOnce([]).mockResolvedValue([batch("DRAFT", [item()]).summary]);
    api.getPayoutProvider.mockResolvedValue({ name: "paystack", configured: true });
    api.createPayoutBatch.mockResolvedValue({ batch: batch("DRAFT", [item()]), excluded: [{ employeeId: "e3", employeeName: "Yaw Waiter", reason: "Paid in cash" }] });
    const user = userEvent.setup();
    render(<PayoutBatchesPanel runId="r1" canCreate />);

    await user.click(await screen.findByRole("button", { name: /Prepare payout/ }));
    expect(api.createPayoutBatch).toHaveBeenCalledWith(session, "r1");
    expect(await screen.findByText("Not included: Yaw Waiter (Paid in cash)")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Review and submit it" })).toHaveAttribute("href", "/hr/payroll/payouts/b1");
    // An open batch blocks preparing another one
    await waitFor(() => expect(screen.getByRole("button", { name: /Prepare payout/ })).toBeDisabled());
  });

  test("an unconfigured provider is called out", async () => {
    perms.list = ["hr.payroll.view"];
    api.getPayoutBatches.mockResolvedValue([]);
    api.getPayoutProvider.mockResolvedValue({ name: "none", configured: false, message: "Set PAYROLL_DISBURSEMENT_PROVIDER to enable payouts." });
    render(<PayoutBatchesPanel />);
    expect(await screen.findByText("Set PAYROLL_DISBURSEMENT_PROVIDER to enable payouts.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Prepare payout/ })).not.toBeInTheDocument();
  });
});
