"use client"; // stock filter form manages search params for stock on hand

import { useSearchParams } from "next/navigation";
import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";

export function StockFiltersForm() {
  const searchParams = useSearchParams();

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
