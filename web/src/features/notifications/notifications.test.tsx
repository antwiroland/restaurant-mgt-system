import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, test, vi } from "vitest";

const session = { accessToken: "t", refreshToken: "r", expiresAtEpochMs: 0, user: { id: "user-1", name: "Ama", role: "MANAGER" } };
const nav = vi.hoisted(() => ({ query: "", replace: vi.fn(), push: vi.fn() }));
const socket = vi.hoisted(() => ({ topics: [] as string[], handlers: [] as (() => void)[], getToken: () => "t" }));

const fetcher = (run: (s: typeof session) => Promise<unknown>) => run(session);
vi.mock("@/components/SessionProvider", () => ({
  useStaffSession: () => ({ session, authenticatedFetch: fetcher }),
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: nav.replace, push: nav.push }),
  usePathname: () => "/notifications",
  useSearchParams: () => new URLSearchParams(nav.query),
}));
vi.mock("next/link", () => ({
  default: ({ href, children, onClick }: { href: string; children: React.ReactNode; onClick?: () => void }) => <a href={href} onClick={onClick}>{children}</a>,
}));
vi.mock("@/lib/realtime", () => ({
  useAccessTokenGetter: () => socket.getToken,
  createRealtimeClient: (config: { onConnect?: () => void }) => {
    const client = {
      subscribe: (topic: string, handler: () => void) => { socket.topics.push(topic); socket.handlers.push(handler); },
      activate: () => config.onConnect?.(),
      deactivate: async () => undefined,
    };
    return client;
  },
}));

const api = vi.hoisted(() => ({
  listNotifications: vi.fn(),
  getUnreadCount: vi.fn(),
  getNotification: vi.fn(),
  markNotificationRead: vi.fn(),
  markNotificationUnread: vi.fn(),
  markAllNotificationsRead: vi.fn(),
}));
vi.mock("@/lib/notificationsApi", () => api);

import { NotificationBell } from "./NotificationBell";
import { NotificationHistory } from "./NotificationHistory";
import { FocusRecord } from "./FocusRecord";
import { groupByTime, safeActionUrl, timeGroup } from "./format";
import type { AppNotification } from "@/lib/notificationsApi";

function note(over: Partial<AppNotification> = {}): AppNotification {
  return {
    id: "n1", type: "INTERVIEW_ASSIGNED", module: "HR", priority: "HIGH", title: "New Interview Assignment",
    message: "You have been assigned to interview Kojo Mensah for the position of Restaurant Manager on 18 December at 10:00 AM.",
    actionLabel: "View Interview", actionUrl: "/hr/my-schedule?focus=i1", createdAt: new Date().toISOString(), read: false, ...over,
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  nav.query = "";
  socket.topics = [];
  socket.handlers = [];
  api.getUnreadCount.mockResolvedValue({ total: 2, byModule: { HR: 1, STORE: 1 } });
  api.listNotifications.mockResolvedValue({
    items: [note(), note({ id: "n2", type: "REQUISITION_REJECTED", module: "STORE", title: "Stock Requisition Rejected", message: "Please review the remarks.", actionLabel: "View Requisition", actionUrl: "/store/requisitions/r1", read: true, createdAt: new Date(Date.now() - 3 * 86_400_000).toISOString() })],
    page: 0, size: 20, total: 2,
  });
  api.markNotificationRead.mockImplementation(async (_s, id: string) => note({ id, read: true }));
  api.markNotificationUnread.mockImplementation(async (_s, id: string) => note({ id, read: false }));
  api.markAllNotificationsRead.mockResolvedValue({ updated: 1 });
});

describe("notification formatting", () => {
  test("groups by day and only follows links inside the app", () => {
    const now = new Date(2026, 11, 15, 12);
    expect(timeGroup(new Date(2026, 11, 15, 8).toISOString(), now)).toBe("Today");
    expect(timeGroup(new Date(2026, 11, 14, 23).toISOString(), now)).toBe("Yesterday");
    expect(timeGroup(new Date(2026, 11, 11).toISOString(), now)).toBe("Earlier this week");
    expect(timeGroup(new Date(2026, 10, 1).toISOString(), now)).toBe("Earlier");
    const groups = groupByTime([note({ createdAt: new Date(2026, 11, 15, 9).toISOString() }), note({ id: "n2", createdAt: new Date(2026, 10, 1).toISOString() })], now);
    expect(groups.map((g) => g.label)).toEqual(["Today", "Earlier"]);
    expect(safeActionUrl("/hr/my-leave?focus=1")).toBe("/hr/my-leave?focus=1");
    expect(safeActionUrl("https://evil.example")).toBeNull();
    expect(safeActionUrl("//evil.example")).toBeNull();
    expect(safeActionUrl(null)).toBeNull();
  });
});

describe("notification bell", () => {
  test("shows the unread count and listens on the person's own topic", async () => {
    render(<NotificationBell />);
    expect(await screen.findByTestId("unread-badge")).toHaveTextContent("2");
    expect(socket.topics).toEqual(["/topic/notifications.user-1"]);
    api.getUnreadCount.mockResolvedValue({ total: 3, byModule: {} });
    await act(async () => socket.handlers[0]());
    await waitFor(() => expect(screen.getByTestId("unread-badge")).toHaveTextContent("3"));
  });

  test("the action marks the notification read and opens its record", async () => {
    render(<NotificationBell />);
    await userEvent.click(await screen.findByRole("button", { name: /Notifications, 2 unread/ }));
    const panel = await screen.findByRole("dialog", { name: "Notifications" });
    expect(within(panel).getByText(/assigned to interview Kojo Mensah/)).toBeInTheDocument();
    await userEvent.click(within(panel).getByRole("button", { name: "View Interview" }));
    await waitFor(() => expect(nav.push).toHaveBeenCalledWith("/hr/my-schedule?focus=i1"));
    expect(api.markNotificationRead).toHaveBeenCalledWith(session, "n1");
    expect(nav.push).toHaveBeenCalledTimes(1);
  });

  test("mark all read clears the badge", async () => {
    render(<NotificationBell />);
    await userEvent.click(await screen.findByRole("button", { name: /Notifications, 2 unread/ }));
    api.getUnreadCount.mockResolvedValue({ total: 0, byModule: {} });
    await userEvent.click(await screen.findByRole("button", { name: "Mark all read" }));
    expect(api.markAllNotificationsRead).toHaveBeenCalledTimes(1);
    await waitFor(() => expect(screen.queryByTestId("unread-badge")).toBeNull());
  });
});

describe("notification history", () => {
  test("groups by time, styles unread, filters by module and pages through the server", async () => {
    render(<NotificationHistory />);
    expect(await screen.findByRole("region", { name: "Today" })).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Earlier this week" })).toBeInTheDocument();
    const items = screen.getAllByTestId("notification");
    expect(items.map((i) => i.getAttribute("data-read"))).toEqual(["false", "true"]);
    expect(api.listNotifications).toHaveBeenCalledWith(session, { module: "", unread: false, page: 0, size: 20 });
    await userEvent.click(screen.getByRole("button", { name: /^Store/ }));
    expect(nav.replace).toHaveBeenLastCalledWith("/notifications?module=STORE", { scroll: false });
    await userEvent.click(screen.getByRole("checkbox", { name: "Unread only" }));
    expect(nav.replace).toHaveBeenLastCalledWith("/notifications?unread=1", { scroll: false });
  });

  test("keeps the filter from the address and marks one read or unread", async () => {
    nav.query = "module=HR&unread=1";
    render(<NotificationHistory />);
    await screen.findAllByTestId("notification");
    expect(api.listNotifications).toHaveBeenCalledWith(session, { module: "HR", unread: true, page: 0, size: 20 });
    await userEvent.click(screen.getAllByRole("button", { name: "Mark read" })[0]);
    expect(api.markNotificationRead).toHaveBeenCalledWith(session, "n1");
    await userEvent.click(screen.getByRole("button", { name: "Mark unread" }));
    expect(api.markNotificationUnread).toHaveBeenCalledWith(session, "n2");
  });

  test("shows an empty state and an error with retry", async () => {
    api.listNotifications.mockResolvedValueOnce({ items: [], page: 0, size: 20, total: 0 });
    const { unmount } = render(<NotificationHistory />);
    expect(await screen.findByText("No notifications yet")).toBeInTheDocument();
    unmount();
    api.listNotifications.mockRejectedValueOnce(new Error("Server unavailable"));
    render(<NotificationHistory />);
    expect(await screen.findByText("Server unavailable")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /try again|retry/i }));
    expect(await screen.findAllByTestId("notification")).toHaveLength(2);
  });

  test("opens a single notification's detail from the address", async () => {
    nav.query = "id=n1";
    api.getNotification.mockResolvedValue(note());
    render(<NotificationHistory />);
    const detail = await screen.findByRole("region", { name: "Notification detail" });
    expect(within(detail).getByText(/Restaurant Manager on 18 December at 10:00 AM/)).toBeInTheDocument();
  });
});

describe("focus on the linked record", () => {
  test("waits for the record to render, then scrolls to and outlines it", async () => {
    nav.query = "focus=rec-7";
    const scroll = vi.fn();
    Element.prototype.scrollIntoView = scroll;
    render(<FocusRecord />);
    const row = document.createElement("div");
    row.setAttribute("data-record-id", "rec-7");
    document.body.appendChild(row);
    await waitFor(() => expect(row.classList.contains("record-focus")).toBe(true));
    expect(scroll).toHaveBeenCalled();
    row.remove();
  });
});
