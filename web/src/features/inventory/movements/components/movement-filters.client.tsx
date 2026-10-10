"use client";

import { useSearchParams } from "next/navigation";
import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { useUpdateSearchParams } from "@/lib/url/use-update-search-params";
import { ALL_REASONS } from "../../adjustments/schemas";
import { REASON_LABELS } from "../../adjustments/mappers";

export interface MovementFiltersFormProps {
  warehouses: { id: string; code: string; name: string }[];
  currentWarehouseId: string;
}

export function MovementFiltersForm({ warehouses, currentWarehouseId }: MovementFiltersFormProps) {
  const searchParams = useSearchParams();
  const update = useUpdateSearchParams();

  return (
    <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-5 rounded-lg border bg-card p-4">
      <FormField label="Warehouse">
        {() => (
          <Select value={currentWarehouseId} onChange={(e) => update({ warehouseId: e.target.value })}>
            {warehouses.map((w) => (
              <option key={w.id} value={w.id}>
                {w.name} ({w.code})
              </option>
            ))}
          </Select>
        )}
      </FormField>

      <FormField label="Product ID">
        {() => (
          <Input
            placeholder="Filter by product..."
            defaultValue={searchParams.get("productId") ?? ""}
            onChange={(e) => update({ productId: e.target.value.trim() || undefined })}
          />
        )}
      </FormField>

      <FormField label="Reason">
        {() => (
          <Select
            defaultValue={searchParams.get("reasonCode") ?? ""}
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

      <FormField label="From date">
        {() => (
          <Input
            type="date"
            defaultValue={searchParams.get("from") ?? ""}
            onChange={(e) => update({ from: e.target.value || undefined })}
          />
        )}
      </FormField>

      <FormField label="To date">
        {() => (
          <Input
            type="date"
            defaultValue={searchParams.get("to") ?? ""}
            onChange={(e) => update({ to: e.target.value || undefined })}
          />
        )}
      </FormField>
    </div>
  );
}
