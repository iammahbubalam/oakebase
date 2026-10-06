"use client"; // filter form manages URL state for movement ledger

import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { useRouter, useSearchParams } from "next/navigation";
import { ALL_REASONS } from "../../adjustments/schemas";
import { REASON_LABELS } from "../../adjustments/mappers";

export interface MovementFiltersFormProps {
  warehouseId: string;
}

export function MovementFiltersForm({ warehouseId }: MovementFiltersFormProps) {
  const router = useRouter();
  const searchParams = useSearchParams();

  const update = (key: string, value: string) => {
    const params = new URLSearchParams(searchParams);
    if (value) params.set(key, value);
    else params.delete(key);
    router.push(`?${params.toString()}`);
  };

  return (
    <div className="grid grid-cols-1 gap-4 sm:grid-cols-4">
      <FormField label="Product ID">
        {() => (
          <Input
            placeholder="Filter by product..."
            defaultValue={searchParams.get("productId") ?? ""}
            onChange={(e) => update("productId", e.target.value)}
          />
        )}
      </FormField>
      <FormField label="Reason">
        {() => (
          <Select
            defaultValue={searchParams.get("reasonCode") ?? ""}
            onChange={(e) => update("reasonCode", e.target.value)}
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
      <FormField label="From">
        {() => (
          <Input
            type="date"
            defaultValue={searchParams.get("from") ?? ""}
            onChange={(e) => update("from", e.target.value)}
          />
        )}
      </FormField>
      <FormField label="To">
        {() => (
          <Input
            type="date"
            defaultValue={searchParams.get("to") ?? ""}
            onChange={(e) => update("to", e.target.value)}
          />
        )}
      </FormField>
    </div>
  );
}
