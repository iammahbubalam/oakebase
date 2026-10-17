"use client"; // the search function runs in the browser, so it is built here and never passed from a server component

import type { PickerOption } from "@/components/patterns/option-picker.client";
import { SearchFilter } from "@/components/patterns/search-filter.client";
import { productSearchKey, searchProducts } from "../pick";

/** The product filter box: every product is searchable, archived ones too (see `ProductFilter`). */
export function ProductSearchFilter({
  organizationId,
  param,
  value,
  selected,
  units,
}: {
  organizationId: string;
  param: string;
  value?: string;
  selected?: PickerOption;
  units: readonly { id: string; code: string }[];
}) {
  return (
    <SearchFilter
      label="Product"
      param={param}
      value={value}
      selected={selected}
      queryKey={productSearchKey(organizationId, false)}
      search={searchProducts(organizationId, { activeOnly: false, units })}
    />
  );
}
