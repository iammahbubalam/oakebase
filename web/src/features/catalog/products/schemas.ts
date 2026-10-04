import * as z from "zod/mini";
import { CODE_MAX_LENGTH, CODE_PATTERN, CODE_RULE_MESSAGE } from "@/domain/code";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import type { components } from "@/generated/schema";

/** The URL parameters of the products list (rule D4): `?q=` searches code prefix or name (core plan 19c). */
export const PRODUCT_FILTERS = {
  q: z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(100))),
};

export type ProductFilters = { q?: string };

const DECIMAL = /^[0-9]+(\.[0-9]+)?$/;

/**
 * The product form, as the user types it (every input is text). It mirrors the backend's own
 * rules — `Code` (A–Z, 0–9, `-`, `_`, max 20, upper-cased) and the Bean Validation on
 * `CreateProductRequest` — so most mistakes are caught before a round trip. The backend stays the
 * authority (rule H5): what it rejects lands on the same fields.
 */
export const productFormSchema = z
  .object({
    code: z
      .string()
      .check(
        z.trim(),
        z.minLength(1, "Enter a code."),
        z.maxLength(CODE_MAX_LENGTH, `At most ${CODE_MAX_LENGTH} characters.`),
        z.regex(CODE_PATTERN, CODE_RULE_MESSAGE),
      ),
    name: z
      .string()
      .check(z.trim(), z.minLength(1, "Enter a name."), z.maxLength(200, "At most 200 characters.")),
    description: z.string().check(z.maxLength(2000, "At most 2000 characters.")),
    baseUomId: z.string().check(z.minLength(1, "Choose the base unit.")),
    categoryId: z.string(),
    taxCodeId: z.string(),
    brand: z.string().check(z.maxLength(100, "At most 100 characters.")),
    barcode: z.string().check(z.maxLength(64, "At most 64 characters.")),
    manufacturer: z.string().check(z.maxLength(200, "At most 200 characters.")),
    packSize: z.string().check(z.maxLength(50, "At most 50 characters.")),
    countryOfOrigin: z.string().check(z.regex(/^([A-Za-z]{2})?$/, "Two letters, e.g. BD.")),
    netWeight: z
      .string()
      .check(
        z.refine(
          (v) => v.trim() === "" || (DECIMAL.test(v.trim()) && Number(v) > 0),
          "A number greater than 0.",
        ),
      ),
    reorderPoint: z
      .string()
      .check(z.refine((v) => v.trim() === "" || DECIMAL.test(v.trim()), "A number, 0 or more.")),
    batchTracked: z.boolean(),
    shelfLifeDays: z
      .string()
      .check(
        z.refine((v) => v.trim() === "" || /^[1-9][0-9]{0,4}$/.test(v.trim()), "Whole days, 1 or more."),
      ),
  })
  .check(
    z.refine((v) => !v.batchTracked || v.shelfLifeDays.trim() !== "", {
      message: "A batch-tracked product needs a shelf life.",
      path: ["shelfLifeDays"],
    }),
  );

export type ProductFormValues = z.infer<typeof productFormSchema>;

/** The form's field names — backend field errors are placed only on these. */
export const PRODUCT_FORM_FIELDS = Object.keys(productFormSchema.def.shape) as (keyof ProductFormValues)[];

type ProductView = components["schemas"]["ProductView"];
type UpdateProductRequest = components["schemas"]["UpdateProductRequest"];

/** Every key of `T` must be written (the compiler catches a forgotten field); values may be `undefined`. */
type EveryField<T> = { [K in keyof Required<T>]: T[K] };

/** An empty form, or one filled from the product being edited. */
export function productFormDefaults(product?: ProductView): ProductFormValues {
  return {
    code: product?.code ?? "",
    name: product?.name ?? "",
    description: product?.description ?? "",
    baseUomId: product?.baseUomId ?? "",
    categoryId: product?.categoryId ?? "",
    taxCodeId: product?.taxCodeId ?? "",
    brand: product?.brand ?? "",
    barcode: product?.barcode ?? "",
    manufacturer: product?.manufacturer ?? "",
    packSize: product?.packSize ?? "",
    countryOfOrigin: product?.countryOfOrigin ?? "",
    netWeight: product?.netWeight ? trimZeros(product.netWeight) : "",
    reorderPoint: product?.reorderPoint ? trimZeros(product.reorderPoint) : "",
    batchTracked: product?.batchTracked ?? false,
    shelfLifeDays: product?.shelfLifeDays ? String(product.shelfLifeDays) : "",
  };
}

/**
 * The request body for the form's values. **Every editable field is sent**: `PUT /products/{id}`
 * replaces the product, so a field left out would be cleared. An empty input means "none". Fields
 * the form does not show (`parentProductId`, `attributes`) are carried over unchanged from `keep`.
 */
export function toProductRequest(
  values: ProductFormValues,
  keep: { parentProductId?: string | null; attributes?: Record<string, unknown> } = {},
): EveryField<UpdateProductRequest> {
  const text = (v: string) => v.trim() || undefined;
  return {
    name: values.name.trim(),
    description: text(values.description),
    baseUomId: values.baseUomId,
    categoryId: text(values.categoryId),
    taxCodeId: text(values.taxCodeId),
    parentProductId: keep.parentProductId ?? undefined,
    brand: text(values.brand),
    barcode: text(values.barcode),
    manufacturer: text(values.manufacturer),
    netWeight: text(values.netWeight),
    packSize: text(values.packSize),
    countryOfOrigin: text(values.countryOfOrigin.toUpperCase()),
    reorderPoint: text(values.reorderPoint),
    attributes: keep.attributes ?? {},
    batchTracked: values.batchTracked,
    shelfLifeDays: values.shelfLifeDays.trim() ? Number(values.shelfLifeDays) : undefined,
  };
}

/** `"10.000000"` → `"10"`, `"2.500000"` → `"2.5"`: how a decimal reads in an input. */
function trimZeros(value: string): string {
  return value.includes(".") ? value.replace(/\.?0+$/, "") : value;
}

/**
 * Business-rule errors (409/422 without a field) that still belong to one field of the form, with
 * the error catalog's wording (docs/core/api/error-catalog.md). Shown under that field.
 */
export const PRODUCT_ERROR_FIELDS: Record<string, FieldErrorRule<ProductFormValues>> = {
  "PRODUCT.CODE_TAKEN": {
    field: "code",
    message: "Another product in this organization already uses this code.",
  },
  "PRODUCT.BARCODE_TAKEN": {
    field: "barcode",
    message: "Another product in this organization already uses this barcode.",
  },
  "PRODUCT.SHELF_LIFE_REQUIRED": {
    field: "shelfLifeDays",
    message: "A batch-tracked product must declare a shelf life in days.",
  },
  "PRODUCT.UOM_NOT_FOUND": { field: "baseUomId", message: "No active unit of measure with that id." },
  "PRODUCT.CATEGORY_NOT_FOUND": { field: "categoryId", message: "No active category in this organization." },
  "PRODUCT.TAX_CODE_NOT_FOUND": { field: "taxCodeId", message: "No active tax code with that id." },
};
