import { attempt } from "@/data/api/attempt";
import type { Session } from "@/domain/access";
import { loadCustomerOption } from "../loaders";
import { canReadCustomers } from "../policies";
import { CustomerSearchFilter } from "./customer-search-filter.client";

/**
 * "Only this customer" for a document list or a pick-the-document screen. Customers are searched as the person types
 * (never loaded whole); only the one already in the URL is read, to show its name. Someone who may not read
 * customers gets no filter. Every customer is offered, archived ones too: money and goods are still found by them.
 */
export async function CustomerFilter({
  session,
  organizationId,
  value,
  param = "customerId",
}: {
  session: Session;
  organizationId: string;
  value?: string;
  param?: string;
}) {
  if (!canReadCustomers(session, organizationId)) return null;
  const selected = value ? await attempt(() => loadCustomerOption(organizationId, value)) : undefined;
  return (
    <CustomerSearchFilter
      organizationId={organizationId}
      param={param}
      value={value}
      selected={selected?.ok ? selected.data : undefined}
    />
  );
}
