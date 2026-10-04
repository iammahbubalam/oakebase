import { describe, expect, it } from "vitest";
import type { StatusMeta } from "@/domain/status";
import { toWarehouseRow, WAREHOUSE_TYPES, type WarehouseType } from "./mappers";

describe("warehouses", () => {
  it("names every type in business words", () => {
    expect(WAREHOUSE_TYPES.COLD_STORAGE.label).toBe("Cold storage");
    // @ts-expect-error — a type without a label must not compile
    const incomplete = { MAIN: { label: "Main", tone: "neutral" } } satisfies Record<
      WarehouseType,
      StatusMeta
    >;
    expect(incomplete).toBeTruthy();
  });

  it("keeps the negative-stock switch and the version", () => {
    const row = toWarehouseRow({
      id: "w1",
      organizationId: "o1",
      code: "WH-MAIN",
      name: "Main",
      type: "MAIN",
      allowNegativeStock: true,
      status: "ACTIVE",
      version: 5,
    });
    expect(row).toMatchObject({ allowNegativeStock: true, version: 5 });
  });
});
