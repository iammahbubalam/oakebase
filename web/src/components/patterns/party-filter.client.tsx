"use client"; // choosing a party updates the URL

import { FormField } from "@/components/patterns/form-field";
import { OptionPicker, type PickerOption } from "@/components/patterns/option-picker.client";
import { useUpdateSearchParams } from "@/lib/url/use-update-search-params";

/**
 * "Only this supplier / customer" for a page that lists documents to choose from. The URL is the state (rule D4):
 * `?supplierId=` or `?customerId=`, parsed on the server with `idParam()`. Type-ahead, so a long list of parties is
 * fine; clearing the box removes the filter. `options` is empty when the user may not read parties — the filter is then left out.
 */
export function PartyFilter({
  label,
  param,
  value,
  options,
}: {
  label: string;
  param: string;
  value?: string;
  options: readonly PickerOption[];
}) {
  const update = useUpdateSearchParams();
  if (options.length === 0) return null;
  return (
    <div className="max-w-sm">
      <FormField label={label}>
        {(field) => (
          <OptionPicker
            {...field}
            options={options}
            value={value ?? ""}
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
