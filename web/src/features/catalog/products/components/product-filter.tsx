import { attempt } from "@/data/api/attempt";
import type { Session } from "@/domain/access";
import { canReadProducts } from "../policies";
import { loadProductPick, loadUnitOptions } from "../reference";
import { ProductSearchFilter } from "./product-search-filter.client";

/**
 * "Only this product" for a ledger or a list. Products are searched as the person types (never loaded whole); only the one
 * already in the URL is read, to show its name. Someone who may not read products gets no filter. Every product is offered,
 * archived ones too: a ledger must find the movements of a product archived since.
 */
export async function ProductFilter({
  session,
  organizationId,
  value,
  param = "productId",
}: {
  session: Session;
  organizationId: string;
  value?: string;
  param?: string;
}) {
  if (!canReadProducts(session, organizationId)) return null;
  const units = await attempt(() => loadUnitOptions());
  const unitList = units.ok ? units.data : [];
  const selected = value ? await attempt(() => loadProductPick(organizationId, value, unitList)) : undefined;
  return (
    <ProductSearchFilter
      organizationId={organizationId}
      param={param}
      value={value}
      selected={selected?.ok ? selected.data : undefined}
      units={unitList}
    />
  );
}
