import type { PickerOption } from "@/components/patterns/option-picker.client";
import type { SearchFn } from "@/components/patterns/search-picker.client";
import { api, unwrap } from "@/data/api/browser";
import { productsKeys } from "./keys";
import type { ProductView } from "./mappers";

/**
 * A product as a picker offers it and a document line needs it: the label and code a person types against, and what the
 * line must know without a second read — the base unit (id for the unit choice, code for a caption) and whether the
 * product is batch-tracked.
 */
export type ProductPick = PickerOption & {
  code: string;
  name: string;
  baseUomId: string;
  /** The base unit's code, "—" when the person may not read units. */
  unit: string;
  batchTracked: boolean;
};

/** How many products one search offers. Typing narrows the rest. */
export const PRODUCT_SEARCH_LIMIT = 20;

type UnitCodes = readonly { id: string; code: string }[];

export function toProductPick(
  product: Pick<ProductView, "id" | "code" | "name" | "baseUomId" | "batchTracked">,
  units: UnitCodes,
): ProductPick {
  return {
    id: product.id,
    label: `${product.code} — ${product.name}`,
    keys: [product.code],
    code: product.code,
    name: product.name,
    baseUomId: product.baseUomId,
    unit: units.find((u) => u.id === product.baseUomId)?.code ?? "—",
    batchTracked: product.batchTracked,
  };
}

/** The cache key of a product picker's searches. */
export const productSearchKey = (organizationId: string, activeOnly: boolean) =>
  productsKeys.search(organizationId, activeOnly);

/**
 * The search a product picker runs: the backend's `?q=` (code starts with it, or name contains it), a few rows at a time.
 * A form offers only active products; a filter offers every one (a ledger must find the movements of a product archived
 * since). `units` (a short global list, read by the page) gives each product its base unit's code; without it the unit reads "—".
 */
export function searchProducts(
  organizationId: string,
  { activeOnly, units = [] }: { activeOnly: boolean; units?: UnitCodes },
): SearchFn<ProductPick> {
  return async (text, signal) => {
    const page = await unwrap(
      api.GET("/api/v1/products", {
        params: { query: { organizationId, q: text || undefined, limit: PRODUCT_SEARCH_LIMIT } },
        signal,
      }),
    );
    return page.items.filter((p) => !activeOnly || p.status === "ACTIVE").map((p) => toProductPick(p, units));
  };
}
