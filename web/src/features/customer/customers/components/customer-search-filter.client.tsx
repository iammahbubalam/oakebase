"use client"; // the search function runs in the browser, so it is built here and never passed from a server component

import type { PickerOption } from "@/components/patterns/option-picker.client";
import { SearchFilter } from "@/components/patterns/search-filter.client";
import { customerSearchKey, searchCustomers } from "../search";

/** The customer filter box: every customer is searchable, archived ones too (see `CustomerFilter`). */
export function CustomerSearchFilter({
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
      label="Customer"
      param={param}
      value={value}
      selected={selected}
      queryKey={customerSearchKey(organizationId, false)}
      search={searchCustomers(organizationId, { activeOnly: false })}
    />
  );
}
