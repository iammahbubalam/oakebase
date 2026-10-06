"use client";

import { useSearchParams } from "next/navigation";
import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";

export function StockFiltersForm() {
  const searchParams = useSearchParams();

  // Similar to movement filters, but for products and includeEmpty toggle
  return (
    <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
      <FormField label="Product ID">
        {() => (
          <Input placeholder="Filter by product..." defaultValue={searchParams.get("productId") ?? ""} />
        )}
      </FormField>
    </div>
  );
}
