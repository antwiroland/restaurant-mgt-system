import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

/*
 * Regression: the API proxy used to drop the X-Table-Access header, so every table request right after a successful
 * phone check came back 403. The scan page took that as "access lost", scanned the table again and verified the
 * phone again by itself, over and over, until the rate limiter answered "Too many requests".
 */

vi.mock("next/navigation", () => ({
  useParams: () => ({ token: "tok-loop" }),
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
}));
vi.mock("@/components/BrandProvider", () => ({ useBrand: () => ({ name: "Test Bistro", currency: "GHS" }) }));
vi.mock("@/components/NavSidebar", () => ({ BrandMark: () => <span data-testid="brand-mark" /> }));
vi.mock("@stomp/stompjs", () => ({
  Client: class {
    activate() {}
    deactivate() {}
    subscribe() {}
  },
}));

import GuestScanMenuPage from "@/app/scan/[token]/page";

type Calls = { access: number; tracking: number; scan: number };

function stubBackend(options: { requiresVerification: boolean; trackingStatus: number }): Calls {
  const calls: Calls = { access: 0, tracking: 0, scan: 0 };
  const json = (status: number, body: unknown) =>
    new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) => {
      if (url.endsWith("/tables/scan")) {
        calls.scan += 1;
        return json(200, { tableId: "t1", tableNumber: "T1", status: "AVAILABLE", requiresVerification: options.requiresVerification });
      }
      if (url.endsWith("/tables/public/tok-loop/access")) {
        calls.access += 1;
        return json(200, { accessToken: `grant-${calls.access}`, expiresAt: new Date(Date.now() + 3_600_000).toISOString(), tableNumber: "T1", joinedExistingSession: false });
      }
      if (url.includes("/tables/tok-loop/tracking")) {
        calls.tracking += 1;
        return options.trackingStatus === 200 ? json(200, []) : json(options.trackingStatus, { message: "Enter your phone number to open this table" });
      }
      if (url.endsWith("/menu/items")) return json(200, []);
      if (url.includes("/dining/public/tables/")) return json(200, { mealCourses: [], courses: [] });
      return json(200, []);
    }),
  );
  return calls;
}

describe("scan page verification", () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.unstubAllGlobals());

  it("verifies a returning guest once and does not loop when the server refuses the new access", async () => {
    window.localStorage.setItem("rm-guest-contact", JSON.stringify({ name: "Ama", phone: "0244000111" }));
    const calls = stubBackend({ requiresVerification: false, trackingStatus: 403 });
    render(<GuestScanMenuPage />);

    expect(await screen.findByText(/couldn't open this table/)).toBeInTheDocument();
    await new Promise((resolve) => setTimeout(resolve, 300));
    expect(calls.access).toBe(1);
    expect(calls.scan).toBe(1);
    // the guest decides when to try again
    expect(screen.getByRole("button", { name: /Continue/ })).toBeEnabled();
  });

  it("asks a guest at a free table once, then opens the table with one request", async () => {
    const calls = stubBackend({ requiresVerification: false, trackingStatus: 200 });
    render(<GuestScanMenuPage />);
    const phone = await screen.findByLabelText("Phone number");
    await userEvent.type(phone, "0244000111");
    const submit = screen.getByRole("button", { name: /See the menu/ });
    await userEvent.dblClick(submit);
    await waitFor(() => expect(calls.tracking).toBeGreaterThan(0));
    await new Promise((resolve) => setTimeout(resolve, 200));
    expect(calls.access).toBe(1);
    expect(window.localStorage.getItem("rm-table-access:tok-loop")).toContain("grant-1");
  });

  it("does not verify again on a refresh while this device still has access", async () => {
    window.localStorage.setItem("rm-guest-contact", JSON.stringify({ name: "Ama", phone: "0244000111" }));
    window.localStorage.setItem(
      "rm-table-access:tok-loop",
      JSON.stringify({ accessToken: "kept", expiresAt: new Date(Date.now() + 3_600_000).toISOString() }),
    );
    const calls = stubBackend({ requiresVerification: true, trackingStatus: 200 });
    render(<GuestScanMenuPage />);
    await waitFor(() => expect(calls.tracking).toBeGreaterThan(0));
    await new Promise((resolve) => setTimeout(resolve, 200));
    expect(calls.access).toBe(0);
    expect(screen.queryByRole("heading", { name: "This table is currently occupied." })).not.toBeInTheDocument();
  });
});
