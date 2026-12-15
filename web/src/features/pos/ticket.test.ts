import { afterEach, describe, expect, it } from "vitest";
import { EMPTY_TICKET, defaultDraftLabel, readLocalTicket, sanitizeTicket, writeLocalTicket } from "./ticket";

describe("POS ticket persistence", () => {
  afterEach(() => window.sessionStorage.clear());

  it("keeps well-formed lines and drops junk from stored JSON", () => {
    const ticket = sanitizeTicket({
      lines: [
        { item: { id: "a", name: "Jollof", price: 40 }, quantity: 2.7 },
        { item: { id: "b", name: "Bad" }, quantity: 1 },
        { quantity: 3 },
        "nonsense",
      ],
      orderType: "TAKEAWAY",
      tableId: 7,
      promoCode: "SAVE",
    });
    expect(ticket.lines).toEqual([{ item: { id: "a", name: "Jollof", price: 40 }, quantity: 2 }]);
    expect(ticket.orderType).toBe("DINE_IN");
    expect(ticket.tableId).toBe("");
    expect(ticket.promoCode).toBe("SAVE");
    expect(sanitizeTicket(null)).toEqual(EMPTY_TICKET);
  });

  it("restores this tab's ticket and the draft it came from", () => {
    const ticket = { ...EMPTY_TICKET, lines: [{ item: { id: "a", name: "Jollof", price: 40 }, quantity: 1 }], tableId: "t1" };
    writeLocalTicket(ticket, { id: "d1", version: 3, label: "Table 4" });
    const restored = readLocalTicket();
    expect(restored.ticket.tableId).toBe("t1");
    expect(restored.draft).toEqual({ id: "d1", version: 3, label: "Table 4" });

    writeLocalTicket(EMPTY_TICKET, null);
    expect(window.sessionStorage.length).toBe(0);
  });

  it("names a parked ticket after the table when there is one", () => {
    expect(defaultDraftLabel(EMPTY_TICKET, "4")).toBe("Table 4");
    expect(defaultDraftLabel({ ...EMPTY_TICKET, orderType: "PICKUP" }, null)).toMatch(/^Pickup /);
  });
});
