import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), replace: vi.fn() }) }));
vi.mock("@/components/BrandProvider", () => ({ useBrand: () => ({ name: "Test Bistro" }) }));
vi.mock("@/components/NavSidebar", () => ({ BrandMark: () => <span data-testid="brand-mark" /> }));

import { TableAccessGate } from "@/components/TableAccessGate";
import { tableTokenFromQr } from "@/components/TableQrScanner";
import {
  TABLE_ACCESS_HEADER,
  TABLE_OCCUPIED_MESSAGE,
  clearTableAccess,
  guardedTableToken,
  loadTableAccess,
  saveTableAccess,
} from "@/features/tables/tableAccess";
import { getPublicTableTracking, getTableScan } from "@/lib/apiClient";

const future = () => new Date(Date.now() + 60_000).toISOString();

function stubFetch(handler: (url: string, init?: RequestInit) => { status: number; body?: unknown }) {
  const fetchMock = vi.fn(async (url: string, init?: RequestInit) => {
    const { status, body } = handler(url, init);
    return new Response(body === undefined ? null : JSON.stringify(body), {
      status,
      headers: { "Content-Type": "application/json" },
    });
  });
  vi.stubGlobal("fetch", fetchMock);
  return fetchMock;
}

describe("table access token", () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.unstubAllGlobals());

  it("knows which requests are about a table", () => {
    expect(guardedTableToken("/orders/public/dine-in/tables/tok-1/tracking")).toBe("tok-1");
    expect(guardedTableToken("/orders/public/dine-in/tables/tok-1/orders/o1/splits")).toBe("tok-1");
    expect(guardedTableToken("/dining/public/tables/tok-2")).toBe("tok-2");
    expect(guardedTableToken("/tables/public/tok-3/requests")).toBe("tok-3");
    expect(guardedTableToken("/orders/public/dine-in", { tableToken: "tok-4", items: [] })).toBe("tok-4");
    expect(guardedTableToken("/tables/public")).toBeNull();
    expect(guardedTableToken("/menu/items")).toBeNull();
    expect(guardedTableToken("/tables/scan", { qrToken: "tok-5" })).toBeNull();
  });

  it("is kept per table until it expires", () => {
    saveTableAccess("tok-a", "secret-a", future());
    saveTableAccess("tok-b", "secret-b", new Date(Date.now() - 1000).toISOString());
    expect(loadTableAccess("tok-a")).toBe("secret-a");
    expect(loadTableAccess("tok-b")).toBeNull();
    expect(loadTableAccess("tok-c")).toBeNull();
    clearTableAccess("tok-a");
    expect(loadTableAccess("tok-a")).toBeNull();
  });

  it("is sent only with requests about its own table", async () => {
    saveTableAccess("tok-a", "secret-a", future());
    const fetchMock = stubFetch(() => ({ status: 200, body: [] }));
    await getPublicTableTracking("tok-a");
    await getPublicTableTracking("tok-b").catch(() => undefined);
    await getTableScan("tok-a").catch(() => undefined);
    const header = (call: number) => new Headers(fetchMock.mock.calls[call][1]?.headers).get(TABLE_ACCESS_HEADER);
    expect(header(0)).toBe("secret-a");
    expect(header(1)).toBeNull();
    expect(header(2)).toBeNull();
  });

  it("reads table links from scanned codes", () => {
    expect(tableTokenFromQr("https://bistro.example/scan/abc123-def")).toBe("abc123-def");
    expect(tableTokenFromQr("abc123-def")).toBe("abc123-def");
    expect(tableTokenFromQr("https://example.com/menu")).toBeNull();
    expect(tableTokenFromQr("not a token!")).toBeNull();
  });
});

describe("occupied table verification screen", () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.unstubAllGlobals());

  it("shows the table and asks for the phone number, revealing nothing else", () => {
    stubFetch(() => ({ status: 500 }));
    render(<TableAccessGate tableToken="tok-a" tableNumber="T7" onVerified={vi.fn()} />);
    expect(screen.getByText("Test Bistro")).toBeInTheDocument();
    expect(screen.getByText("T7")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "This table is currently occupied." })).toBeInTheDocument();
    expect(screen.getByLabelText("Phone number")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Continue/ })).toBeInTheDocument();
  });

  it("checks the format before asking the server", async () => {
    const fetchMock = stubFetch(() => ({ status: 200 }));
    render(<TableAccessGate tableToken="tok-a" tableNumber="T7" onVerified={vi.fn()} />);
    await userEvent.type(screen.getByLabelText("Phone number"), "12");
    await userEvent.click(screen.getByRole("button", { name: /Continue/ }));
    expect(await screen.findByText(/Enter your phone number/)).toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("opens the table when the server accepts the number", async () => {
    const fetchMock = stubFetch(() => ({
      status: 200,
      body: { accessToken: "granted", expiresAt: future(), tableNumber: "T7", joinedExistingSession: true },
    }));
    const onVerified = vi.fn();
    render(<TableAccessGate tableToken="tok-a" tableNumber="T7" onVerified={onVerified} />);
    await userEvent.type(screen.getByLabelText("Phone number"), "+233 24 400 0111");
    await userEvent.click(screen.getByRole("button", { name: /Continue/ }));
    await waitFor(() => expect(onVerified).toHaveBeenCalledWith("+233 24 400 0111"));
    expect(fetchMock.mock.calls[0][0]).toContain("/tables/public/tok-a/access");
    expect(JSON.parse(String(fetchMock.mock.calls[0][1]?.body))).toEqual({ phone: "+233 24 400 0111" });
    expect(loadTableAccess("tok-a")).toBe("granted");
  });

  it("shows exactly the occupied message and a way to scan another table for a wrong number", async () => {
    stubFetch(() => ({ status: 403, body: { status: 403, message: TABLE_OCCUPIED_MESSAGE } }));
    const onVerified = vi.fn();
    render(<TableAccessGate tableToken="tok-a" tableNumber="T7" onVerified={onVerified} />);
    await userEvent.type(screen.getByLabelText("Phone number"), "0244999888");
    await userEvent.click(screen.getByRole("button", { name: /Continue/ }));
    expect(await screen.findByText("Table Occupied. Please scan a different table.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Scan another table/ })).toBeInTheDocument();
    expect(onVerified).not.toHaveBeenCalled();
    expect(loadTableAccess("tok-a")).toBeNull();
  });
});
