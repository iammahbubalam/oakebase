import { attempt } from "@/data/api/attempt";
import type { Session } from "@/domain/access";
import { loadSupplierOption } from "../loaders";
import { canReadSuppliers } from "../policies";
import { SupplierSearchFilter } from "./supplier-search-filter.client";

/**
 * "Only this supplier" for a document list or a pick-the-document screen. Suppliers are searched as the person types
 * (never loaded whole); only the one already in the URL is read, to show its name. Someone who may not read
 * suppliers gets no filter. Every supplier is offered, archived ones too: old documents are still found by them.
 */
export async function SupplierFilter({
  session,
  organizationId,
  value,
  param = "supplierId",
}: {
  session: Session;
  organizationId: string;
  value?: string;
  param?: string;
}) {
  if (!canReadSuppliers(session, organizationId)) return null;
  const selected = value ? await attempt(() => loadSupplierOption(organizationId, value)) : undefined;
  return (
    <SupplierSearchFilter
      organizationId={organizationId}
      param={param}
      value={value}
      selected={selected?.ok ? selected.data : undefined}
    />
  );
}
