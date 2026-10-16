import { describe, expect, it } from "vitest";
import { dateErrorFields, DATE_REFUSAL_MESSAGES } from "./date-errors";

describe("dateErrorFields", () => {
  it("places each of the four date refusals on the named field, with its own sentence", () => {
    const rules = dateErrorFields<{ occurredAt: string }>("occurredAt");
    expect(Object.keys(rules).sort()).toEqual([
      "ACCOUNTING.NO_PERIOD_FOR_DATE",
      "ACCOUNTING.PERIOD_CLOSED",
      "COMMON.DATE_TOO_FAR_AHEAD",
      "COMMON.DATE_TOO_FAR_BACK",
    ]);
    for (const [code, rule] of Object.entries(rules)) {
      expect(rule.field).toBe("occurredAt");
      expect(rule.message).toBe(DATE_REFUSAL_MESSAGES[code as keyof typeof DATE_REFUSAL_MESSAGES]);
    }
  });

  it("each message says what to do, and none names a permission or the server", () => {
    for (const message of Object.values(DATE_REFUSAL_MESSAGES)) {
      expect(message).toMatch(/Check|Choose|ask|accountant/i);
      expect(message).not.toMatch(/permission|server|403|422/i);
    }
  });
});
