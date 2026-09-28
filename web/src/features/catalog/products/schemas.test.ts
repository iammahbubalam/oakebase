import { describe, expect, it } from "vitest";
import { productFormDefaults, productFormSchema, toProductRequest, type ProductFormValues } from "./schemas";

const valid: ProductFormValues = { ...productFormDefaults(), code: "milk-1", name: "Milk", baseUomId: "u1" };
/** The first message per field — what the form shows. */
const errorsOf = (v: ProductFormValues) => {
  const out: Record<string, string> = {};
  for (const issue of productFormSchema.safeParse(v).error?.issues ?? [])
    out[issue.path.join(".")] ??= issue.message;
  return out;
};

describe("product form schema (mirrors the backend's rules)", () => {
  it("accepts the minimum: code, name, base unit", () => {
    expect(productFormSchema.safeParse(valid).success).toBe(true);
  });

  it("checks the code like the backend's Code type", () => {
    expect(errorsOf({ ...valid, code: "" }).code).toBe("Enter a code.");
    expect(errorsOf({ ...valid, code: "has space" }).code).toMatch(/Letters, digits/);
    expect(errorsOf({ ...valid, code: "-LEADING" }).code).toMatch(/starting with/);
    expect(errorsOf({ ...valid, code: "X".repeat(21) }).code).toBe("At most 20 characters.");
  });

  it("requires a shelf life for batch-tracked products", () => {
    expect(errorsOf({ ...valid, batchTracked: true }).shelfLifeDays).toBe(
      "A batch-tracked product needs a shelf life.",
    );
    expect(errorsOf({ ...valid, batchTracked: true, shelfLifeDays: "5" })).toEqual({});
  });

  it("checks numbers: net weight > 0, reorder point ≥ 0, country two letters", () => {
    expect(errorsOf({ ...valid, netWeight: "0" }).netWeight).toBeDefined();
    expect(errorsOf({ ...valid, reorderPoint: "-1" }).reorderPoint).toBeDefined();
    expect(errorsOf({ ...valid, reorderPoint: "0" })).toEqual({});
    expect(errorsOf({ ...valid, countryOfOrigin: "BGD" }).countryOfOrigin).toBeDefined();
  });
});

describe("toProductRequest", () => {
  it("sends every editable field — a PUT clears what it does not get", () => {
    const body = toProductRequest(valid, { parentProductId: "p0", attributes: { fat: "3%" } });
    expect(Object.keys(body).sort()).toEqual(
      [
        "attributes",
        "barcode",
        "baseUomId",
        "batchTracked",
        "brand",
        "categoryId",
        "countryOfOrigin",
        "description",
        "manufacturer",
        "name",
        "netWeight",
        "packSize",
        "parentProductId",
        "reorderPoint",
        "shelfLifeDays",
        "taxCodeId",
      ].sort(),
    );
    expect(body.parentProductId).toBe("p0");
    expect(body.attributes).toEqual({ fat: "3%" });
  });

  it("turns empty inputs into 'none' and upper-cases the country", () => {
    const body = toProductRequest({ ...valid, brand: "  ", countryOfOrigin: "bd", shelfLifeDays: "7" });
    expect(body.brand).toBeUndefined();
    expect(body.countryOfOrigin).toBe("BD");
    expect(body.shelfLifeDays).toBe(7);
  });

  it("fills the edit form from the product, decimals without trailing zeros", () => {
    const d = productFormDefaults({ reorderPoint: "10.500000", netWeight: null, shelfLifeDays: 5 } as never);
    expect(d.reorderPoint).toBe("10.5");
    expect(d.shelfLifeDays).toBe("5");
  });
});
