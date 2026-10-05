import { describe, expect, it } from "vitest";
import { batchFormDefaults, batchFormSchema, toCreateBatchRequest } from "./schemas";

describe("batchFormSchema", () => {
  it("accepts valid batch input", () => {
    expect(
      batchFormSchema.safeParse({
        batchNo: "LOT-001",
        manufacturedOn: "2026-01-01",
        expiresOn: "2026-12-31",
      }).success,
    ).toBe(true);
  });

  it("rejects empty batch number", () => {
    expect(
      batchFormSchema.safeParse({
        batchNo: "",
        manufacturedOn: "2026-01-01",
        expiresOn: "2026-12-31",
      }).success,
    ).toBe(false);
  });

  it("rejects expiry date before manufacture date", () => {
    expect(
      batchFormSchema.safeParse({
        batchNo: "LOT-001",
        manufacturedOn: "2026-12-31",
        expiresOn: "2026-01-01",
      }).success,
    ).toBe(false);
  });

  it("builds CreateBatchRequest with normalized code", () => {
    const request = toCreateBatchRequest(
      {
        batchNo: " lot-001 ",
        manufacturedOn: "2026-01-01",
        expiresOn: "2026-12-31",
      },
      "p-123",
    );
    expect(request).toEqual({
      productId: "p-123",
      batchNo: "LOT-001",
      manufacturedOn: "2026-01-01",
      expiresOn: "2026-12-31",
    });
  });

  it("returns default blank values", () => {
    expect(batchFormDefaults()).toEqual({
      batchNo: "",
      manufacturedOn: "",
      expiresOn: "",
    });
  });
});
