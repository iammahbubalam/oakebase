"use client";

import { DateRangeFilter } from "@/components/patterns/date-range-filter.client";
import { FormField } from "@/components/patterns/form-field";
import { OptionPicker, type PickerOption } from "@/components/patterns/option-picker.client";
import { Select } from "@/components/ui/select";
import { useUpdateSearchParams } from "@/lib/url/use-update-search-params";
import { ALL_REASONS } from "../../adjustments/schemas";
import { REASON_LABELS } from "../../adjustments/mappers";
import type { MovementFilters } from "../schemas";

export interface MovementFiltersFormProps {
  warehouses: { id: string; code: string; name: string }[];
  currentWarehouseId: string;
  /** What the URL says (dates as `YYYY-MM-DD`), not the instants the request uses. */
  urlFilters: Pick<MovementFilters, "productId" | "reasonCode" | "from" | "to">;
  /** Empty when the user may not read products: the product box is then left out. */
  productOptions: readonly PickerOption[];
}

export function MovementFiltersForm({
  warehouses,
  currentWarehouseId,
  urlFilters,
  productOptions,
}: MovementFiltersFormProps) {
  const update = useUpdateSearchParams();

  return (
    <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-5 rounded-lg border bg-card p-4">
      <FormField label="Warehouse">
        {(field) => (
          <Select
            {...field}
            value={currentWarehouseId}
            onChange={(e) => update({ warehouseId: e.target.value })}
          >
            {warehouses.map((w) => (
              <option key={w.id} value={w.id}>
                {w.name} ({w.code})
              </option>
            ))}
          </Select>
        )}
      </FormField>

      {productOptions.length > 0 && (
        <FormField label="Product">
          {(field) => (
            <OptionPicker
              {...field}
              options={productOptions}
              value={urlFilters.productId ?? ""}
              placeholder="Type a code or name"
              onChange={(id) => {
                if (id !== (urlFilters.productId ?? "")) update({ productId: id || undefined });
              }}
            />
          )}
        </FormField>
      )}

      <FormField label="Reason">
        {(field) => (
          <Select
            {...field}
            value={urlFilters.reasonCode ?? ""}
            onChange={(e) => update({ reasonCode: e.target.value || undefined })}
          >
            <option value="">All reasons</option>
            {ALL_REASONS.map((code) => (
              <option key={code} value={code}>
                {REASON_LABELS[code]}
              </option>
            ))}
          </Select>
        )}
      </FormField>

      <DateRangeFilter from={urlFilters.from} to={urlFilters.to} />
    </div>
  );
}
