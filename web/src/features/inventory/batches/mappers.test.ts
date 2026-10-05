import { describe, expect, it } from "vitest";
import { BATCH_STATUS, toBatchRow, type BatchView } from "./mappers";

const sampleBatchView: BatchView = {
  id: "b-1",
  productId: "p-1",
  batchNo: "LOT-2026-A",
  manufacturedOn: "2026-01-15",
  expiresOn: "2027-01-15",
  status: "ACTIVE",
  version: 1,
};

describe("batches mappers", () => {
  it("maps BatchView to BatchRow", () => {
    expect(toBatchRow(sampleBatchView)).toEqual({
      id: "b-1",
      productId: "p-1",
      batchNo: "LOT-2026-A",
      manufacturedOn: "2026-01-15",
      expiresOn: "2027-01-15",
      status: "ACTIVE",
      version: 1,
    });
  });

  it("defines status metadata for all statuses", () => {
    expect(BATCH_STATUS.ACTIVE.label).toBe("Active");
    expect(BATCH_STATUS.EXPIRED.label).toBe("Expired");
    expect(BATCH_STATUS.BLOCKED.label).toBe("Blocked");
  });
});
