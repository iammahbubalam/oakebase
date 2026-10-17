"use client"; // the search function runs in the browser, so it is built here and never passed from a server component

import type { PickerOption } from "@/components/patterns/option-picker.client";
import { SearchFilter } from "@/components/patterns/search-filter.client";
import { searchSuppliers, supplierSearchKey } from "../search";

/** The supplier filter box: every supplier is searchable, archived ones too (see `SupplierFilter`). */
export function SupplierSearchFilter({
  organizationId,
  param,
  value,
  selected,
}: {
  organizationId: string;
  param: string;
  value?: string;
  selected?: PickerOption;
}) {
  return (
    <SearchFilter
      label="Supplier"
      param={param}
      value={value}
      selected={selected}
      queryKey={supplierSearchKey(organizationId, false)}
      search={searchSuppliers(organizationId, { activeOnly: false })}
    />
  );
}
