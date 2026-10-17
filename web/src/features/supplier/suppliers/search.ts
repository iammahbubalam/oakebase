import type { PickerOption } from "@/components/patterns/option-picker.client";
import type { SearchFn } from "@/components/patterns/search-picker.client";
import { api, unwrap } from "@/data/api/browser";
import { suppliersKeys } from "./keys";
import { toSupplierOption } from "./mappers";

/** How many suppliers one search offers. Typing narrows the rest. */
export const SUPPLIER_SEARCH_LIMIT = 20;

/** The cache key of a supplier picker's searches. */
export const supplierSearchKey = (organizationId: string, activeOnly: boolean) =>
  suppliersKeys.search(organizationId, activeOnly);

/**
 * The search a supplier picker runs: the backend's `?q=` (code starts with it, or name contains it), a few rows at a
 * time. A form offers only active suppliers (a new document is never raised against an archived one); a filter offers
 * every one (a list of old documents must be filterable by a supplier archived since).
 */
export function searchSuppliers(
  organizationId: string,
  { activeOnly }: { activeOnly: boolean },
): SearchFn<PickerOption> {
  return async (text, signal) => {
    const page = await unwrap(
      api.GET("/api/v1/suppliers", {
        params: { query: { organizationId, q: text || undefined, limit: SUPPLIER_SEARCH_LIMIT } },
        signal,
      }),
    );
    return page.items.filter((s) => !activeOnly || s.status === "ACTIVE").map(toSupplierOption);
  };
}
