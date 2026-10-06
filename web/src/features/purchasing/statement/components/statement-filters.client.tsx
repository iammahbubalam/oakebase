"use client"; // statement filters manage date range query params

import { useRouter, useSearchParams } from "next/navigation";
import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";

export function StatementFiltersForm() {
  const router = useRouter();
  const searchParams = useSearchParams();

  const update = (key: string, value: string) => {
    const params = new URLSearchParams(searchParams);
    if (value) params.set(key, value);
    else params.delete(key);
    router.push(`?${params.toString()}`);
  };

  return (
    <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
      <FormField label="From date">
        {() => (
          <Input
            type="date"
            defaultValue={searchParams.get("from") ?? ""}
            onChange={(e) => update("from", e.target.value)}
          />
        )}
      </FormField>

      <FormField label="To date">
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
