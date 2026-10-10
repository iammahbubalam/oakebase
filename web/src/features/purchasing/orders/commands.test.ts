import { describe, expect, it } from "vitest";
import { PURCHASE_ORDER_COMMAND, canReceiveStatus, purchaseOrderCommands } from "./commands";
import { PO_STATUS, type POStatus } from "./mappers";

describe("purchase order commands mirror the backend's transitions", () => {
  const expected: Record<POStatus, string[]> = {
    DRAFT: ["approve", "cancel"],
    APPROVED: ["cancel"],
    PARTIALLY_RECEIVED: ["close"],
    RECEIVED: [],
    CANCELLED: [],
    CLOSED: [],
  };

  it.each(Object.entries(expected))("%s → %j", (status, commands) => {
    expect(purchaseOrderCommands(status as POStatus)).toEqual(commands);
  });

  it("covers every status the backend knows", () => {
    expect(Object.keys(expected).sort()).toEqual(Object.keys(PO_STATUS).sort());
  });

  it("only cancel is destructive", () => {
    expect(
      Object.entries(PURCHASE_ORDER_COMMAND)
        .filter(([, meta]) => meta.destructive)
        .map(([name]) => name),
    ).toEqual(["cancel"]);
  });

  it("goods can be received only against an approved or partly received order", () => {
    const receivable = (Object.keys(expected) as POStatus[]).filter(canReceiveStatus);
    expect(receivable).toEqual(["APPROVED", "PARTIALLY_RECEIVED"]);
  });
});
