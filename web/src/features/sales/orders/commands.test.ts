import { describe, expect, it } from "vitest";
import { SALES_ORDER_COMMAND, salesOrderCommands } from "./commands";
import { SO_STATUS, type SOStatus } from "./mappers";

describe("sales order commands mirror the backend's transitions", () => {
  const expected: Record<SOStatus, string[]> = {
    DRAFT: ["confirm", "cancel"],
    CONFIRMED: ["cancel"],
    PARTIALLY_DELIVERED: ["close"],
    DELIVERED: [],
    CLOSED: [],
    CANCELLED: [],
  };

  it.each(Object.entries(expected))("%s → %j", (status, commands) => {
    expect(salesOrderCommands(status as SOStatus)).toEqual(commands);
  });

  it("covers every status the backend knows", () => {
    expect(Object.keys(expected).sort()).toEqual(Object.keys(SO_STATUS).sort());
  });

  it("only the cancel command is destructive", () => {
    const destructive = Object.entries(SALES_ORDER_COMMAND)
      .filter(([, meta]) => meta.destructive)
      .map(([name]) => name);
    expect(destructive).toEqual(["cancel"]);
  });
});
