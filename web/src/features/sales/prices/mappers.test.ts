import { describe, expect, it } from "vitest";
import { toCustomerPriceRows, type CustomerPrice } from "./mappers";

const price = (over: Partial<CustomerPrice> & { id: string }): CustomerPrice => ({
  organizationId: "org-1",
  customerId: "c-1",
  productId: "p-1",
  productCode: "MILK",
  productName: "Milk",
  uomId: "u-1",
  uomCode: "L",
  unitPrice: "70.0000",
  effectiveFrom: "2026-01-01T00:00:00Z",
  createdAt: "2026-01-01T00:00:00Z",
  ...over,
});
const NOW = new Date("2026-06-01T00:00:00Z");

describe("customer price history", () => {
  it("marks the latest started price current, older ones superseded, later ones scheduled", () => {
    const rows = toCustomerPriceRows(
      [
        price({ id: "old", effectiveFrom: "2026-01-01T00:00:00Z", unitPrice: "70.0000" }),
        price({ id: "now", effectiveFrom: "2026-05-01T00:00:00Z", unitPrice: "75.0000" }),
        price({ id: "next", effectiveFrom: "2026-09-01T00:00:00Z", unitPrice: "80.0000" }),
      ],
      NOW,
    );
    const byId = Object.fromEntries(rows.map((r) => [r.id, r]));
    expect(byId.now).toMatchObject({ isCurrent: true, isScheduled: false });
    expect(byId.old).toMatchObject({ isCurrent: false, isScheduled: false });
    expect(byId.next).toMatchObject({ isCurrent: false, isScheduled: true });
  });

  it("is newest first within a product, and products in code order", () => {
    const rows = toCustomerPriceRows(
      [
        price({ id: "g1", productId: "p-2", productCode: "GHEE", effectiveFrom: "2026-02-01T00:00:00Z" }),
        price({ id: "m1", effectiveFrom: "2026-01-01T00:00:00Z" }),
        price({ id: "m2", effectiveFrom: "2026-03-01T00:00:00Z" }),
      ],
      NOW,
    );
    expect(rows.map((r) => r.id)).toEqual(["g1", "m2", "m1"]);
  });

  it("each product and unit has its own current price", () => {
    const rows = toCustomerPriceRows(
      [
        price({ id: "a", uomId: "u-1", uomCode: "L" }),
        price({ id: "b", uomId: "u-2", uomCode: "ML", unitPrice: "0.0700" }),
      ],
      NOW,
    );
    expect(rows.every((r) => r.isCurrent)).toBe(true);
  });

  it("with nothing started yet, nothing is current", () => {
    const rows = toCustomerPriceRows([price({ id: "future", effectiveFrom: "2027-01-01T00:00:00Z" })], NOW);
    expect(rows[0]).toMatchObject({ isCurrent: false, isScheduled: true });
  });

  it("an empty history is empty", () => {
    expect(toCustomerPriceRows([], NOW)).toEqual([]);
  });
});
