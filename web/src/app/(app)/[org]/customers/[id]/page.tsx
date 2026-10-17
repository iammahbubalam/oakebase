import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { CustomerDetail } from "@/features/customer";
import { canReadSalesFinance } from "@/features/sales/server";
import {
  canLocateCustomers,
  canManageCustomers,
  loadCustomer,
  loadCustomerAddresses,
  loadCustomerContacts,
  loadCustomerInteractions,
} from "@/features/customer/server";

export const metadata: Metadata = { title: "Customer" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function CustomerRoute({ params }: PageProps<"/[org]/customers/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  const [customer, addresses, contacts, interactions] = await Promise.all([
    attempt(() => loadCustomer(organization.id, id)),
    attempt(() => loadCustomerAddresses(id)),
    attempt(() => loadCustomerContacts(id)),
    attempt(() => loadCustomerInteractions(organization.id, id)),
  ]);
  if (!customer.ok) return <ErrorState error={customer.error} />;
  return (
    <CustomerDetail
      customer={customer.data}
      organizationId={organization.id}
      orgSlug={organization.slug}
      currency={organization.baseCurrency}
      timeZone={organization.timezone}
      canManage={canManageCustomers(session, organization.id)}
      canLocate={canLocateCustomers(session, organization.id)}
      canViewStatement={canReadSalesFinance(session, organization.id)}
      addresses={addresses.ok ? addresses.data : []}
      contacts={contacts.ok ? contacts.data : []}
      interactionsState={interactions.ok ? interactions.data : undefined}
    />
  );
}
