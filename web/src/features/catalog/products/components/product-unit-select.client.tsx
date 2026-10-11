"use client"; // loads the product's conversions when it is chosen

import { useQuery } from "@tanstack/react-query";
import { api, unwrap } from "@/data/api/browser";
import { orgKey } from "@/data/query/keys";
import { Select } from "@/components/ui/select";
import { unitChoices, type Unit } from "../unit-choices";

/**
 * Which unit a document line is in. A product with no conversions has one unit, shown as plain text; one with
 * conversions (cases, boxes…) gets a choice, base unit first. The conversions are read when the product is chosen and
 * cached for a few minutes. `value` is the chosen unit's id, or "" for the base unit; `onChange` receives the id of a
 * non-base unit or "" for the base unit, so an untouched line keeps meaning "per base unit".
 */
export function ProductUnitSelect({
  organizationId,
  productId,
  baseUomId,
  units,
  value,
  onChange,
  ...field
}: {
  organizationId: string;
  productId: string;
  baseUomId: string;
  units: readonly Unit[];
  value: string;
  onChange: (uomId: string) => void;
  id?: string;
  "aria-label"?: string;
}) {
  const conversions = useQuery({
    queryKey: [...orgKey(organizationId, "catalog", "products"), productId, "conversions"],
    queryFn: () =>
      unwrap(api.GET("/api/v1/products/{productId}/conversions", { params: { path: { productId } } })),
    staleTime: 5 * 60_000,
  });
  // A failed or odd answer means "no other units": the line stays usable in the base unit.
  const choices = unitChoices(baseUomId, Array.isArray(conversions.data) ? conversions.data : [], units);
  const base = choices.find((c) => c.isBase);

  if (choices.length <= 1) {
    return base ? <span className="text-xs text-muted-foreground">{base.code}</span> : null;
  }
  return (
    <Select
      {...field}
      aria-label={field["aria-label"] ?? "Unit"}
      value={value || baseUomId}
      onChange={(e) => onChange(e.target.value === baseUomId ? "" : e.target.value)}
    >
      {choices.map((c) => (
        <option key={c.id} value={c.id}>
          {c.code}
        </option>
      ))}
    </Select>
  );
}
