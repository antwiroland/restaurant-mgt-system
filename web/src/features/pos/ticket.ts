import type { CartLine, OrderType } from "./cart";

/**
 * Everything on a POS ticket that is not yet an order. Kept in this tab's sessionStorage (instant restore after a
 * reload or navigation) and, when parked, on the server as a draft. Prices in it are display-only: placing the
 * order re-prices everything on the server.
 */
export type PosTicket = {
  v: 1;
  lines: CartLine[];
  orderType: OrderType;
  tableId: string;
  promoCode: string;
  orderNotes: string;
  tipAmount: string;
  deliveryAddress: string;
  deliveryZoneId: string;
};

/** The parked draft this ticket was resumed from, so placing the order can remove it. */
export type ActiveDraft = { id: string; version: number; label: string };

export const EMPTY_TICKET: PosTicket = {
  v: 1,
  lines: [],
  orderType: "DINE_IN",
  tableId: "",
  promoCode: "",
  orderNotes: "",
  tipAmount: "",
  deliveryAddress: "",
  deliveryZoneId: "",
};

const LOCAL_KEY = "pos-ticket-v1";
const ORDER_TYPES: OrderType[] = ["DINE_IN", "PICKUP", "DELIVERY"];

/** Keeps only well-formed lines and known fields from stored JSON. */
export function sanitizeTicket(raw: unknown): PosTicket {
  if (!raw || typeof raw !== "object") return EMPTY_TICKET;
  const value = raw as Partial<PosTicket>;
  const text = (input: unknown) => (typeof input === "string" ? input : "");
  const lines = Array.isArray(value.lines)
    ? value.lines
        .filter(
          (line): line is CartLine =>
            !!line &&
            typeof line === "object" &&
            !!line.item &&
            typeof line.item.id === "string" &&
            typeof line.item.name === "string" &&
            Number.isFinite(line.item.price) &&
            Number.isFinite(line.quantity) &&
            line.quantity > 0,
        )
        .map((line) => ({ ...line, quantity: Math.min(999, Math.floor(line.quantity)) }))
    : [];
  return {
    v: 1,
    lines,
    orderType: ORDER_TYPES.includes(value.orderType as OrderType) ? (value.orderType as OrderType) : "DINE_IN",
    tableId: text(value.tableId),
    promoCode: text(value.promoCode),
    orderNotes: text(value.orderNotes),
    tipAmount: text(value.tipAmount),
    deliveryAddress: text(value.deliveryAddress),
    deliveryZoneId: text(value.deliveryZoneId),
  };
}

export function isEmptyTicket(ticket: PosTicket) {
  return ticket.lines.length === 0;
}

type LocalState = { ticket: PosTicket; draft: ActiveDraft | null };

export function readLocalTicket(): LocalState {
  try {
    const raw = window.sessionStorage.getItem(LOCAL_KEY);
    if (!raw) return { ticket: EMPTY_TICKET, draft: null };
    const parsed = JSON.parse(raw) as { ticket?: unknown; draft?: ActiveDraft | null };
    const draft = parsed.draft && typeof parsed.draft.id === "string" ? parsed.draft : null;
    return { ticket: sanitizeTicket(parsed.ticket), draft };
  } catch {
    return { ticket: EMPTY_TICKET, draft: null };
  }
}

export function writeLocalTicket(ticket: PosTicket, draft: ActiveDraft | null) {
  try {
    if (isEmptyTicket(ticket) && !draft) {
      window.sessionStorage.removeItem(LOCAL_KEY);
    } else {
      window.sessionStorage.setItem(LOCAL_KEY, JSON.stringify({ ticket, draft }));
    }
  } catch {
    /* autosave is best effort */
  }
}

/** A default name for a parked ticket: the table if there is one, else the time. */
export function defaultDraftLabel(ticket: PosTicket, tableNumber?: string | null) {
  if (ticket.orderType === "DINE_IN" && tableNumber) return `Table ${tableNumber}`;
  const time = new Date().toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
  return `${ticket.orderType === "DELIVERY" ? "Delivery" : ticket.orderType === "PICKUP" ? "Pickup" : "Ticket"} ${time}`;
}
