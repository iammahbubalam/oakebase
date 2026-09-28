import { MoneyText } from "@/components/patterns/money-text";
import type { PriceShown } from "../mappers";
import { SetPriceForm } from "./set-price-form.client";

/**
 * The organization's current selling price (W-033). The backend keeps only the current price; a
 * customer's own price is a sales feature. "No price set" is a normal state, not an error.
 */
export function ProductPrice({
  organizationId,
  productId,
  price,
  currency,
  canManage,
}: {
  organizationId: string;
  productId: string;
  price: PriceShown | null;
  currency: string | null;
  canManage: boolean;
}) {
  return (
    <section className="rounded-lg border p-4" aria-labelledby="price-title">
      <h2 id="price-title" className="mb-1 text-sm font-semibold">
        Selling price
      </h2>
      <p className="mb-3 text-xs text-muted-foreground">Per base unit, before any customer-specific price.</p>
      {price ? (
        <p className="text-2xl font-semibold">
          <MoneyText amount={price.amount} currency={currency} />
        </p>
      ) : (
        <p className="text-sm text-muted-foreground">No price set.</p>
      )}
      {canManage && (
        <div className="mt-4 border-t pt-4">
          <SetPriceForm organizationId={organizationId} productId={productId} current={price} />
        </div>
      )}
    </section>
  );
}
