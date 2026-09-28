import { describe, expect, it } from "vitest";
import { toLookups, toProductDetail, toProductRow, type ProductView } from "./mappers";

const view = {
  id: "p1",
  organizationId: "o1",
  code: "MILK-1",
  name: "Fresh Milk 1 L",
  description: null,
  barcode: "8901",
  brand: null,
  manufacturer: null,
  countryOfOrigin: "BD",
  netWeight: null,
  packSize: null,
  baseUomId: "u1",
  categoryId: "c1",
  taxCodeId: null,
  parentProductId: null,
  batchTracked: true,
  shelfLifeDays: 5,
  reorderPoint: "10.000000",
  attributes: { fat: "3.5%" },
  status: "ACTIVE",
  version: 3,
} as ProductView;

const references = {
  units: [{ id: "u1", code: "ltr", name: "Litre" }],
  categories: [{ id: "c1", code: "DAIRY", name: "Dairy" }],
  taxCodes: [{ id: "t1", code: "VAT15", name: "VAT 15%" }],
};

describe("toProductRow", () => {
  const lookups = toLookups(references);

  it("keeps only the columns the list shows, with names instead of ids", () => {
    expect(toProductRow(view, lookups)).toEqual({
      id: "p1",
      code: "MILK-1",
      name: "Fresh Milk 1 L",
      unit: "ltr",
      category: "Dairy",
      status: "ACTIVE",
    });
  });

  it("has no category when the product has none", () => {
    expect(toProductRow({ ...view, categoryId: null }, lookups).category).toBeNull();
  });

  it("shows a dash for a unit or category the user may not read", () => {
    const row = toProductRow(view, { units: {}, categories: {} });
    expect(row.unit).toBe("—");
    expect(row.category).toBe("—");
  });

  it("keeps the archived status for the badge", () => {
    expect(toProductRow({ ...view, status: "ARCHIVED" }, lookups).status).toBe("ARCHIVED");
  });
});

describe("toProductDetail", () => {
  it("names unit, category and tax code, keeps the version for edits", () => {
    const detail = toProductDetail({ ...view, taxCodeId: "t1" }, references, null, []);
    expect(detail).toMatchObject({
      unit: "Litre (ltr)",
      category: "Dairy",
      taxCode: "VAT 15% (VAT15)",
      batchTracked: true,
      shelfLifeDays: 5,
      version: 3,
      parent: null,
      variants: [],
    });
  });

  it("no tax code is null, an unreadable one is a dash", () => {
    expect(toProductDetail(view, references, null, []).taxCode).toBeNull();
    expect(toProductDetail({ ...view, taxCodeId: "t9" }, references, null, []).taxCode).toBe("—");
  });

  it("links the parent and the variants by code and name", () => {
    const parent = { ...view, id: "p0", code: "MILK", name: "Milk" } as ProductView;
    const variant = {
      ...view,
      id: "p2",
      code: "MILK-2",
      name: "Milk 2 L",
      status: "ARCHIVED",
    } as ProductView;
    const detail = toProductDetail(view, references, parent, [variant]);
    expect(detail.parent).toEqual({ id: "p0", code: "MILK", name: "Milk", status: "ACTIVE" });
    expect(detail.variants).toEqual([{ id: "p2", code: "MILK-2", name: "Milk 2 L", status: "ARCHIVED" }]);
  });
});
