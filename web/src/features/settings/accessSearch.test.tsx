import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, test, vi } from "vitest";

const session = { accessToken: "t", refreshToken: "r", expiresAtEpochMs: 0, user: { id: "u", name: "Admin", role: "ADMIN" } };
const nav = vi.hoisted(() => ({ query: "", replace: vi.fn() }));

vi.mock("@/components/SessionProvider", () => ({
  useStaffSession: () => ({ session, authenticatedFetch: (run: (s: typeof session) => Promise<unknown>) => run(session) }),
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: nav.replace, push: vi.fn() }),
  usePathname: () => "/settings/access",
  useSearchParams: () => new URLSearchParams(nav.query),
}));
vi.mock("next/link", () => ({
  default: ({ href, children }: { href: string; children: React.ReactNode }) => <a href={href}>{children}</a>,
}));

const api = vi.hoisted(() => ({
  getSettingsAccess: vi.fn(),
  searchAccessStaff: vi.fn(),
  setSettingsAccess: vi.fn(),
}));
vi.mock("@/lib/settingsApi", async (importOriginal) => ({ ...(await importOriginal<typeof import("@/lib/settingsApi")>()), ...api }));

import { AccessSection } from "./AccessSection";
import type { AccessStaffPage, AccessStaffRow } from "@/lib/settingsApi";

function row(over: Partial<AccessStaffRow>): AccessStaffRow {
  return {
    userId: "u1", name: "Ama Mensah", firstName: "Ama", lastName: "Mensah", employeeNumber: "EMP-0001", email: "ama@kenvo.test",
    phone: "+233244111222", role: "MANAGER", active: true, departmentId: null, departmentName: null, permissions: [], ...over,
  };
}

function page(items: AccessStaffRow[], over: Partial<AccessStaffPage> = {}): AccessStaffPage {
  return {
    items, page: 0, size: 20, total: items.length,
    roles: [{ value: "MANAGER", label: "Manager" }, { value: "CHEF", label: "Chef" }],
    departments: [{ value: "d1", label: "Kitchen" }],
    ...over,
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  nav.query = "";
  api.getSettingsAccess.mockResolvedValue({ grantable: ["settings.payroll.view", "settings.payroll.manage"], users: [] });
  api.searchAccessStaff.mockResolvedValue(page([row({}), row({ userId: "u2", name: "Kojo Asante", role: "CHEF" })]));
});

describe("Settings → Access staff search", () => {
  test("asks the server for one page and lists the staff", async () => {
    render(<AccessSection />);
    expect(await screen.findByText("Kojo Asante")).toBeInTheDocument();
    expect(api.searchAccessStaff).toHaveBeenCalledTimes(1);
    expect(api.searchAccessStaff.mock.calls[0][1]).toMatchObject({ q: "", page: 0, size: 20 });
  });

  test("searches on the server after typing stops, and can be cleared", async () => {
    render(<AccessSection />);
    await screen.findByText("Kojo Asante");
    api.searchAccessStaff.mockResolvedValue(page([row({ userId: "u2", name: "Kojo Asante", role: "CHEF" })]));
    await userEvent.type(screen.getByPlaceholderText(/Search staff/), "kojo");
    await waitFor(() => expect(api.searchAccessStaff).toHaveBeenLastCalledWith(session, expect.objectContaining({ q: "kojo", page: 0 })));
    // one request for the finished word, not one per letter
    expect(api.searchAccessStaff.mock.calls.filter(([, f]) => f.q && f.q !== "kojo")).toHaveLength(0);
    expect(nav.replace).toHaveBeenLastCalledWith("/settings/access?q=kojo", { scroll: false });

    await userEvent.click(screen.getByRole("button", { name: /Clear search/ }));
    await waitFor(() => expect(api.searchAccessStaff).toHaveBeenLastCalledWith(session, expect.objectContaining({ q: "" })));
    expect(screen.getByPlaceholderText(/Search staff/)).toHaveValue("");
  });

  test("combines filters with the search and starts again from the first page", async () => {
    nav.query = "q=a&page=2";
    render(<AccessSection />);
    await screen.findByText("Kojo Asante");
    expect(api.searchAccessStaff.mock.calls[0][1]).toMatchObject({ q: "a", page: 2 });

    await userEvent.selectOptions(screen.getByLabelText("Role"), "CHEF");
    await waitFor(() => expect(api.searchAccessStaff).toHaveBeenLastCalledWith(session, expect.objectContaining({ q: "a", role: "CHEF", page: 0 })));
    await userEvent.selectOptions(screen.getByLabelText("Account"), "INACTIVE");
    await userEvent.selectOptions(screen.getByLabelText("Department"), "d1");
    await userEvent.selectOptions(screen.getByLabelText("Settings access"), "NONE");
    await waitFor(() => expect(api.searchAccessStaff).toHaveBeenLastCalledWith(session,
      expect.objectContaining({ role: "CHEF", status: "INACTIVE", departmentId: "d1", access: "NONE" })));
    expect(nav.replace).toHaveBeenLastCalledWith("/settings/access?q=a&role=CHEF&status=INACTIVE&department=d1&access=NONE", { scroll: false });
  });

  test("keeps the search when coming back to the page", async () => {
    nav.query = "q=kojo&role=CHEF&status=ACTIVE";
    render(<AccessSection />);
    await screen.findByText("Kojo Asante");
    expect(screen.getByPlaceholderText(/Search staff/)).toHaveValue("kojo");
    expect(screen.getByLabelText("Role")).toHaveValue("CHEF");
    expect(screen.getByLabelText("Account")).toHaveValue("ACTIVE");
    expect(api.searchAccessStaff.mock.calls[0][1]).toMatchObject({ q: "kojo", role: "CHEF", status: "ACTIVE" });
  });

  test("pages through results with the search applied", async () => {
    api.searchAccessStaff.mockResolvedValue(page([row({})], { total: 45 }));
    nav.query = "q=a";
    render(<AccessSection />);
    await screen.findByText("Ama Mensah");
    await userEvent.click(screen.getByRole("button", { name: /Next/ }));
    await waitFor(() => expect(api.searchAccessStaff).toHaveBeenLastCalledWith(session, expect.objectContaining({ q: "a", page: 1 })));
  });

  test("says so when nothing matches", async () => {
    api.searchAccessStaff.mockResolvedValue(page([]));
    nav.query = "q=zzz";
    render(<AccessSection />);
    expect(await screen.findByText("No staff match your search")).toBeInTheDocument();
  });

  test("shows an error with a retry", async () => {
    api.searchAccessStaff.mockRejectedValueOnce(new Error("Backend down"));
    render(<AccessSection />);
    expect(await screen.findByText("Backend down")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /Try again|Retry/ }));
    expect(await screen.findByText("Kojo Asante")).toBeInTheDocument();
  });

  test("changing access still works from a search result", async () => {
    api.setSettingsAccess.mockResolvedValue({ userId: "u2", name: "Kojo Asante", role: "CHEF", permissions: ["settings.payroll.view"] });
    render(<AccessSection />);
    await userEvent.click(await screen.findByRole("button", { name: "Change settings access for Kojo Asante" }));
    await userEvent.selectOptions(screen.getByLabelText("Payroll"), "view");
    await userEvent.click(screen.getByRole("button", { name: /Save access/ }));
    expect(await screen.findByText("Saved for Kojo Asante.")).toBeInTheDocument();
    expect(api.setSettingsAccess).toHaveBeenCalledWith(session, "u2", ["settings.payroll.view"]);
    expect(screen.getByText("Settings: payroll.view")).toBeInTheDocument();
  });
});
