import { describe, expect, it } from "vitest";
import { describeCancellation, ghs } from "@/app/(site)/reserve/DepositPanel";

describe("reservation deposit wording", () => {
  it("formats amounts in cedis", () => {
    expect(ghs(50)).toBe("GHS 50.00");
    expect(ghs("12.5")).toBe("GHS 12.50");
    expect(ghs(null)).toBe("GHS 0.00");
  });

  it("tells the guest what a late cancellation costs", () => {
    expect(describeCancellation({ free: false, refund: 30, fee: 20, kept: 20, owed: 0 })).toBe(
      "GHS 30.00 of your deposit will be refunded, GHS 20.00 will be kept as a late cancellation fee.",
    );
  });

  it("says a free cancellation is free", () => {
    expect(describeCancellation({ free: true, refund: 0, fee: 0, kept: 0, owed: 0 })).toBe("Cancelling now is free of charge.");
  });

  it("mentions a fee owed above the deposit and a non-refundable deposit", () => {
    expect(describeCancellation({ free: false, refund: 0, fee: 80, kept: 50, owed: 30 })).toBe(
      "GHS 50.00 will be kept as a late cancellation fee, GHS 30.00 will be recorded as owed.",
    );
    expect(describeCancellation({ free: true, refund: 0, fee: 0, kept: 40, owed: 0 })).toBe(
      "GHS 40.00 will be kept as a non-refundable deposit.",
    );
  });

  it("has nothing to say without a quote", () => {
    expect(describeCancellation(null)).toBeNull();
  });
});
