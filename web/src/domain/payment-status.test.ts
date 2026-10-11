import { describe, expect, it } from "vitest";
import { PAYMENT_STATUSES, PAYMENT_STATUS_OPTIONS, paymentStatusQuery } from "./payment-status";

describe("payment status filter", () => {
  it("the backend gets a one-item list, or nothing when no status is chosen", () => {
    expect(paymentStatusQuery("UNPAID")).toEqual(["UNPAID"]);
    expect(paymentStatusQuery(undefined)).toBeUndefined();
  });
  it("offers exactly the statuses the backend knows, in words", () => {
    expect(PAYMENT_STATUS_OPTIONS.map((o) => o.value)).toEqual([...PAYMENT_STATUSES]);
  });
});
