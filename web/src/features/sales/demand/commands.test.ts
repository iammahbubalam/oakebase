import { describe, expect, it } from "vitest";
import { PREPARE_BATCH_SIZE, inBatches, pendingTemplateIds } from "./commands";

describe("inBatches", () => {
  it("the backend takes 200 standing orders a call", () => {
    expect(PREPARE_BATCH_SIZE).toBe(200);
  });

  it("an empty list is no call; up to 200 is one; 201 is two (200 and 1)", () => {
    const ids = (n: number) => Array.from({ length: n }, (_, i) => `t-${i}`);
    expect(inBatches([])).toEqual([]);
    expect(inBatches(ids(200)).map((b) => b.length)).toEqual([200]);
    expect(inBatches(ids(201)).map((b) => b.length)).toEqual([200, 1]);
    expect(inBatches(ids(450)).map((b) => b.length)).toEqual([200, 200, 50]);
  });

  it("keeps every id once and in order", () => {
    const all = Array.from({ length: 5 }, (_, i) => i);
    expect(inBatches(all, 2).flat()).toEqual(all);
  });
});

describe("pendingTemplateIds", () => {
  it("only the standing orders that have no draft yet", () => {
    expect(
      pendingTemplateIds([
        { templateId: "a", orderId: null },
        { templateId: "b", orderId: "so-1" },
        { templateId: "c", orderId: undefined },
      ]),
    ).toEqual(["a", "c"]);
  });
});
