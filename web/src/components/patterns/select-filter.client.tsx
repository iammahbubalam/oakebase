"use client"; // choosing an option updates the URL

import { FormField } from "@/components/patterns/form-field";
import { Select } from "@/components/ui/select";
import { useUpdateSearchParams } from "@/lib/url/use-update-search-params";

/**
 * A short fixed list as a filter — a status, a warehouse, a reason. The URL is the state (rule D4): the chosen
 * option's value goes to `?<param>=`, "All" removes it. A value in the URL that is not among the options (a
 * stale link) shows as "All" because the page already ignored it when parsing.
 */
export function SelectFilter({
  label,
  param,
  value,
  options,
  allLabel = "All",
  required = false,
}: {
  label: string;
  param: string;
  value?: string;
  options: readonly { value: string; label: string }[];
  allLabel?: string;
  /** The choice cannot be "All" (a warehouse): there is no empty option, and a missing value shows the first option. */
  required?: boolean;
}) {
  const update = useUpdateSearchParams();
  const current = options.some((o) => o.value === value) ? value : required ? (options[0]?.value ?? "") : "";
  return (
    <FormField label={label}>
      {(field) => (
        <Select
          {...field}
          value={current ?? ""}
          onChange={(e) => update({ [param]: e.target.value || undefined })}
        >
          {!required && <option value="">{allLabel}</option>}
          {options.map((o) => (
            <option key={o.value} value={o.value}>
              {o.label}
            </option>
          ))}
        </Select>
      )}
    </FormField>
  );
}
