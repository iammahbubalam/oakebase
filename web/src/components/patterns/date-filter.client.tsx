"use client"; // choosing a date updates the URL

import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";
import { useUpdateSearchParams } from "@/lib/url/use-update-search-params";

/** One date for a page that shows a single day (`?date=2026-10-12`). Clearing it goes back to the page's default (today). */
export function DateFilter({
  label,
  param = "date",
  value,
}: {
  label: string;
  param?: string;
  value?: string;
}) {
  const update = useUpdateSearchParams();
  return (
    <FormField label={label}>
      {(field) => (
        <Input
          {...field}
          type="date"
          value={value ?? ""}
          onChange={(e) => update({ [param]: e.target.value || undefined })}
        />
      )}
    </FormField>
  );
}
