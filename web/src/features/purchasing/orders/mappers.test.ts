import { describe, expect, it } from "vitest";
import { toPurchaseOrderResponseRow, type PurchaseOrderResponse } from "./mappers";

// A backend payload as the API returns it. Fill in the fields the mapper reads.
const view = { id: "0192a000-0000-7000-8000-000000000001" } as PurchaseOrderResponse;

describe("toPurchaseOrderResponseRow", () => {
  it("keeps the id", () => {
    expect(toPurchaseOrderResponseRow(view).id).toBe(view.id);
  });
});
