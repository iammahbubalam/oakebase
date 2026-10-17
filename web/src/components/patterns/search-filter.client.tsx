"use client"; // choosing a row updates the URL

import { FormField } from "@/components/patterns/form-field";
import type { PickerOption } from "@/components/patterns/option-picker.client";
import { SearchPicker, type SearchFn } from "@/components/patterns/search-picker.client";
import { useUpdateSearchParams } from "@/lib/url/use-update-search-params";

/**
 * "Only this customer / supplier / product" for a page that lists documents — the long-list twin of `PartyFilter`.
 * The URL is the state (rule D4): `?customerId=`, parsed on the server with `idParam()`. The rows are searched on the
 * server as the person types, and the one already chosen comes in as `selected` (the page read just that row), so
 * the page never loads a whole table for a filter. Clearing the box removes the filter.
 */
export function SearchFilter({
  label,
  param,
  value,
  selected,
  queryKey,
  search,
}: {
  label: string;
  param: string;
  /** The id in the URL, if any. */
  value?: string;
  /** The row `value` stands for, read by the page. */
  selected?: PickerOption;
  queryKey: readonly unknown[];
  search: SearchFn<PickerOption>;
}) {
  const update = useUpdateSearchParams();
  return (
    <div className="max-w-sm">
      <FormField label={label}>
        {(field) => (
          <SearchPicker
            {...field}
            queryKey={queryKey}
            search={search}
            value={value ?? ""}
            selected={selected}
            placeholder="All — type a name to narrow"
            onChange={(id) => {
              if (id !== (value ?? "")) update({ [param]: id || undefined });
            }}
          />
        )}
      </FormField>
    </div>
  );
}
