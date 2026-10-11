import type { components } from "@/generated/schema";

export type CustomerPrice = components["schemas"]["CustomerPriceResponse"];

export type CustomerPriceRow = {
  id: string;
  productId: string;
  productCode: string;
  productName: string;
  uomCode: string;
  unitPrice: string;
  effectiveFrom: string;
  /** In force now: the latest price of its product and unit that has already started. */
  isCurrent: boolean;
  /** Starts in the future. */
  isScheduled: boolean;
};

/**
 * The price history as the page shows it: grouped by product (code order) with the newest price first, and each
 * price marked *current* (the latest one already in force for its product and unit), *scheduled* (starts later) or
 * neither (superseded). Prices are history and never edited (`SALES.CUSTOMER_PRICE_EXISTS`).
 */
export function toCustomerPriceRows(prices: readonly CustomerPrice[], now: Date): CustomerPriceRow[] {
  const nowMs = now.getTime();
  const started = (p: CustomerPrice) => Date.parse(p.effectiveFrom) <= nowMs;
  const currentIds = new Set<string>();
  const latest = new Map<string, CustomerPrice>();
  for (const price of prices) {
    if (!started(price)) continue;
    const key = `${price.productId}|${price.uomId}`;
    const best = latest.get(key);
    if (!best || Date.parse(price.effectiveFrom) > Date.parse(best.effectiveFrom)) latest.set(key, price);
  }
  for (const price of latest.values()) currentIds.add(price.id);

  return [...prices]
    .sort(
      (a, b) =>
        a.productCode.localeCompare(b.productCode) ||
        a.uomCode.localeCompare(b.uomCode) ||
        Date.parse(b.effectiveFrom) - Date.parse(a.effectiveFrom),
    )
    .map((price) => ({
      id: price.id,
      productId: price.productId,
      productCode: price.productCode,
      productName: price.productName,
      uomCode: price.uomCode,
      unitPrice: price.unitPrice,
      effectiveFrom: price.effectiveFrom,
      isCurrent: currentIds.has(price.id),
      isScheduled: !started(price),
    }));
}
