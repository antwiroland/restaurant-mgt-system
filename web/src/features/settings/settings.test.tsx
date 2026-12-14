import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, test, vi } from "vitest";

const session = { accessToken: "t", refreshToken: "r", expiresAtEpochMs: 0, user: { id: "u", name: "Admin", role: "ADMIN" } };
const route = vi.hoisted(() => ({ section: "payments", path: "/settings/payments" }));

vi.mock("@/components/SessionProvider", () => ({
  useStaffSession: () => ({ session, authenticatedFetch: (run: (s: typeof session) => Promise<unknown>) => run(session) }),
}));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: React.ReactNode }) => <a href={href} {...rest}>{children}</a>,
}));
vi.mock("next/navigation", () => ({
  useParams: () => ({ section: route.section }),
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => route.path,
}));
vi.mock("@/features/hr/HrAccessContext", () => ({
  useHrAccess: () => ({ access: {}, loading: false, refresh: vi.fn(), can: () => false }),
}));

const api = vi.hoisted(() => ({
  getSettingsOverview: vi.fn(),
  getPaymentSettings: vi.fn(),
  savePaymentSettings: vi.fn(),
  getOrderSettings: vi.fn(),
  saveOrderSettings: vi.fn(),
  removeOrderOverride: vi.fn(),
  getEmailSettings: vi.fn(),
  saveEmailTemplate: vi.fn(),
}));
vi.mock("@/lib/settingsApi", async (importOriginal) => ({ ...(await importOriginal<typeof import("@/lib/settingsApi")>()), ...api }));
const client = vi.hoisted(() => ({ getBranches: vi.fn() }));
vi.mock("@/lib/apiClient", async (importOriginal) => ({ ...(await importOriginal<typeof import("@/lib/apiClient")>()), ...client }));

import SettingsSectionPage from "@/app/(staff)/settings/[section]/page";
import { OrdersSection } from "./BranchScopedSections";
import { PaymentsSection } from "./MailPaymentsSections";
import { EmailSection } from "./MessagingSections";
import { SettingsShell } from "./SettingsShell";
import type { EmailView, OrdersView, PaymentsView, SettingsOverview } from "@/lib/settingsApi";

const SECRET = "sk_test_shouldNeverBeOnScreen";

function payments(over: Partial<PaymentsView> = {}): PaymentsView {
  return {
    gateway: "PAYSTACK", paystackEnvironment: "TEST", paystackPublicKey: "pk_test_x", paystackSecretKeySet: true, callbackUrl: null,
    cashEnabled: true, mobileMoneyEnabled: true, cardEnabled: true, onlineChannels: ["mobile_money", "card"], requireOpenShiftForCash: true,
    pendingCheckAfterMinutes: 15, currency: "GHS", webhookUrl: "https://shop.test/api/rm/payments/webhook",
    meta: { version: 3, updatedAt: "2026-12-01T10:00:00Z", updatedBy: "Ama" }, ...over,
  };
}

function overview(over: Partial<SettingsOverview> = {}): SettingsOverview {
  return {
    canManageAccess: false,
    sections: [
      { key: "general", label: "General", sensitive: false, canView: true, canManage: false, branchOverrides: false },
      { key: "orders", label: "Orders", sensitive: false, canView: true, canManage: false, branchOverrides: true },
      { key: "payments", label: "Payments", sensitive: true, canView: false, canManage: false, branchOverrides: false },
    ],
    ...over,
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  client.getBranches.mockResolvedValue([{ id: "b-ksi", code: "KSI", name: "Kumasi" }]);
});

describe("payments settings", () => {
  test("the secret key is never shown, and replacing it asks for confirmation before saving", async () => {
    api.getPaymentSettings.mockResolvedValue(payments());
    api.savePaymentSettings.mockResolvedValue(payments({ meta: { version: 4 } }));
    const user = userEvent.setup();
    render(<PaymentsSection canManage />);

    const secret = await screen.findByLabelText("Secret key");
    expect(secret).toHaveValue("");
    expect(screen.getByText("Saved")).toBeInTheDocument();
    // No field holds a key value: the saved secret never reaches the page.
    for (const input of Array.from(document.querySelectorAll("input"))) expect(input.value).not.toMatch(/^sk_/);

    await user.type(secret, SECRET);
    await user.click(screen.getByRole("button", { name: /save changes/i }));
    expect(await screen.findByText("Replace the Paystack secret key?")).toBeInTheDocument();
    expect(api.savePaymentSettings).not.toHaveBeenCalled();

    await user.click(screen.getByRole("button", { name: "Save" }));
    await waitFor(() => expect(api.savePaymentSettings).toHaveBeenCalledTimes(1));
    const request = api.savePaymentSettings.mock.calls[0][1];
    expect(request).toMatchObject({ paystackSecretKey: SECRET, version: 3, gateway: "PAYSTACK" });
    expect(await screen.findByText(/in effect now/i)).toBeInTheDocument();
    expect(screen.getByLabelText("Secret key")).toHaveValue("");
  });

  test("an untouched secret is sent as null so the saved one is kept", async () => {
    api.getPaymentSettings.mockResolvedValue(payments());
    api.savePaymentSettings.mockResolvedValue(payments());
    const user = userEvent.setup();
    render(<PaymentsSection canManage />);
    await user.clear(await screen.findByLabelText(/^Re-check unconfirmed payments after/));
    await user.type(screen.getByLabelText(/^Re-check unconfirmed payments after/), "20");
    await user.click(screen.getByRole("button", { name: /save changes/i }));
    await waitFor(() => expect(api.savePaymentSettings).toHaveBeenCalled());
    expect(api.savePaymentSettings.mock.calls[0][1]).toMatchObject({ paystackSecretKey: null, pendingCheckAfterMinutes: 20 });
  });

  test("switching every payment method off is refused before anything is sent", async () => {
    api.getPaymentSettings.mockResolvedValue(payments({ gateway: "SIMULATED" }));
    const user = userEvent.setup();
    render(<PaymentsSection canManage />);
    for (const label of ["Cash", "Mobile Money", "Card"]) await user.click(await screen.findByRole("checkbox", { name: label }));
    await user.click(screen.getByRole("button", { name: /save changes/i }));
    expect(await screen.findByText("Keep at least one payment method on.")).toBeInTheDocument();
    expect(api.savePaymentSettings).not.toHaveBeenCalled();
  });

  test("a save that lost a race says so and offers a reload", async () => {
    api.getPaymentSettings.mockResolvedValue(payments({ gateway: "SIMULATED" }));
    api.savePaymentSettings.mockRejectedValue(Object.assign(new Error("Settings were changed by someone else"), { status: 409 }));
    const user = userEvent.setup();
    render(<PaymentsSection canManage />);
    await user.click(await screen.findByRole("checkbox", { name: /open cash shift/i }));
    await user.click(screen.getByRole("button", { name: /save changes/i }));
    expect(await screen.findByText(/someone else saved these settings/i)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Reload" }));
    await waitFor(() => expect(api.getPaymentSettings).toHaveBeenCalledTimes(2));
  });

  test("viewers see the values but cannot change or save them", async () => {
    api.getPaymentSettings.mockResolvedValue(payments());
    render(<PaymentsSection canManage={false} />);
    expect(await screen.findByRole("checkbox", { name: "Cash" })).toBeDisabled();
    expect(screen.queryByRole("button", { name: /save changes/i })).not.toBeInTheDocument();
    expect(screen.getByText(/ask an administrator/i)).toBeInTheDocument();
  });
});

describe("branch overrides", () => {
  const values = {
    acceptingOnlineOrders: true, pausedMessage: null, pickupEnabled: true, deliveryEnabled: true, minimumOrderAmount: 0,
    customerCanCancelPending: true, unpaidPickupExpiryMinutes: 30, groupOrderIdleExpiryHours: 24, feedbackWindowDays: 14, defaultBranchId: null,
  };
  const branchValues = Object.fromEntries(Object.keys(values).map((k) => [k, null])) as unknown as OrdersView["values"];

  test("a branch inherits until it sets its own value, and saves only branch fields", async () => {
    api.getOrderSettings.mockImplementation((_s, branchId) => Promise.resolve<OrdersView>(branchId
      ? { branchId, branchName: "Kumasi", values: branchValues, effective: values, overrides: [], meta: { version: 0 } }
      : { values, effective: values, overrides: [], meta: { version: 2 } }));
    api.saveOrderSettings.mockImplementation(() => Promise.resolve<OrdersView>({
      branchId: "b-ksi", values: { ...branchValues, acceptingOnlineOrders: false }, effective: { ...values, acceptingOnlineOrders: false },
      overrides: [{ branchId: "b-ksi", branchName: "Kumasi" }], meta: { version: 1 },
    }));
    const user = userEvent.setup();
    render(<OrdersSection canManage />);

    await screen.findByRole("checkbox", { name: /^Accept online orders/ });
    await user.selectOptions(screen.getByLabelText("Settings for"), "b-ksi");
    await waitFor(() => expect(api.getOrderSettings).toHaveBeenLastCalledWith(session, "b-ksi"));
    const accepting = await screen.findByLabelText(/^Accept online orders/);
    expect(accepting).toHaveValue("inherit");
    expect(within(accepting).getByRole("option", { name: "Same as organisation (on)" })).toBeInTheDocument();
    expect(screen.queryByText("Timing and routing")).not.toBeInTheDocument();

    await user.selectOptions(accepting, "off");
    await user.click(screen.getByRole("button", { name: /save changes/i }));
    expect(await screen.findByText("Pause online orders?")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Save" }));
    await waitFor(() => expect(api.saveOrderSettings).toHaveBeenCalled());
    const request = api.saveOrderSettings.mock.calls[0][1];
    expect(request).toMatchObject({ branchId: "b-ksi", acceptingOnlineOrders: false, pickupEnabled: null });
    expect(request).not.toHaveProperty("feedbackWindowDays");
    expect(await screen.findByRole("button", { name: "Use organisation settings" })).toBeInTheDocument();
  });
});

describe("email templates", () => {
  test("an unknown placeholder blocks saving", async () => {
    const view: EmailView = {
      enabled: true, staffCopyAddress: null, mailDelivering: true, meta: { version: 1 },
      templates: [{ type: "ORDER_CONFIRMATION", label: "Order placed", audience: "Customers", placeholders: ["venue", "orderNumber"],
        enabled: true, subject: "Order {{orderNumber}}", body: "Thanks from {{venue}}", customised: false }],
    };
    api.getEmailSettings.mockResolvedValue(view);
    const user = userEvent.setup();
    render(<EmailSection canManage />);
    const body = await screen.findByLabelText(/^Message/);
    await user.type(body, " {{{{password}}");
    expect(await screen.findByText(/Unknown placeholder/)).toBeInTheDocument();
    const saves = screen.getAllByRole("button", { name: "Save" });
    expect(saves[saves.length - 1]).toBeDisabled();
    expect(api.saveEmailTemplate).not.toHaveBeenCalled();
  });
});

describe("navigation and access", () => {
  test("the sidebar lists only the sections this user may see", async () => {
    api.getSettingsOverview.mockResolvedValue(overview());
    route.section = "general";
    route.path = "/settings/general";
    render(<SettingsShell><p>content</p></SettingsShell>);
    expect(await screen.findByRole("link", { name: /General/ })).toHaveAttribute("href", "/settings/general");
    expect(screen.getByRole("link", { name: /Orders/ })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Payments/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Access/ })).not.toBeInTheDocument();
  });

  test("opening a section without access shows a message instead of the form", async () => {
    api.getSettingsOverview.mockResolvedValue(overview());
    route.section = "payments";
    route.path = "/settings/payments";
    render(<SettingsShell><SettingsSectionPage /></SettingsShell>);
    expect(await screen.findByText("You don't have access to these settings")).toBeInTheDocument();
    expect(api.getPaymentSettings).not.toHaveBeenCalled();
  });
});
