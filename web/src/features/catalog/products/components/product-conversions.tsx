import { formatQuantity } from "@/domain/quantity";
import type { ConversionRow } from "../mappers";
import type { ReferenceOption } from "../reference-option";
import { AddConversionForm } from "./add-conversion-form.client";
import { DeleteConversionButton } from "./delete-conversion-button.client";

/**
 * The product's unit conversions (W-032): which other units its lines may be entered in. A line in
 * a unit without a conversion is refused (`PRODUCT.CONVERSION_NOT_DEFINED`).
 */
export function ProductConversions({
  productId,
  baseUnit,
  conversions,
  units,
  baseUomId,
  canManage,
}: {
  productId: string;
  baseUnit: string;
  conversions: ConversionRow[];
  units: ReferenceOption[];
  baseUomId: string;
  canManage: boolean;
}) {
  return (
    <section className="rounded-lg border p-4" aria-labelledby="conversions-title">
      <h2 id="conversions-title" className="mb-1 text-sm font-semibold">
        Unit conversions
      </h2>
      <p className="mb-3 text-xs text-muted-foreground">
        Other units this product can be ordered, received or sold in.
      </p>
      {conversions.length === 0 ? (
        <p className="text-sm text-muted-foreground">Only the base unit ({baseUnit}).</p>
      ) : (
        <ul className="divide-y text-sm">
          {conversions.map((c) => (
            <li key={c.id} className="flex items-center justify-between gap-2 py-1.5">
              <span>
                1 {c.from} = <span className="tabular-nums">{formatQuantity(c.factor)}</span> {c.to}
              </span>
              {canManage && <DeleteConversionButton productId={productId} conversion={c} />}
            </li>
          ))}
        </ul>
      )}
      {canManage && (
        <div className="mt-4 border-t pt-4">
          <AddConversionForm
            productId={productId}
            units={units.filter((u) => u.active)}
            baseUomId={baseUomId}
          />
        </div>
      )}
    </section>
  );
}
