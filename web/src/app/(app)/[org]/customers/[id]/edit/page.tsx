import type { Metadata } from "next";
import { isUuid } from "@/lib/url/ids";
import { redirect, notFound } from "next/navigation";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { CustomerForm, customerFormDefaults } from "@/features/customer";
import { canManageCustomers, loadCustomer } from "@/features/customer/server";
import { orgPath } from "@/lib/url/org-path";

export const metadata: Metadata = { title: "Edit customer" };

export default async function EditCustomerRoute({ params }: PageProps<"/[org]/customers/[id]/edit">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;
  if (!canManageCustomers(session, organization.id)) return <NoPermission what="editing customers" />;

  const loaded = await attempt(() => loadCustomer(organization.id, id));
  if (!loaded.ok) return <ErrorState error={loaded.error} />;
  const customer = loaded.data;
  // An archived customer cannot be modified (COMMON.ARCHIVED): back to its page, which offers Activate.
  if (customer.status === "ARCHIVED") redirect(orgPath(organization.slug, `/customers/${customer.id}`));
  return (
    <>
      <PageHeader title={`Edit ${customer.name}`} />
      <CustomerForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        currency={organization.baseCurrency}
        defaults={customerFormDefaults(customer)}
        customer={{
          id: customer.id,
          code: customer.code,
          version: customer.version,
          assignedTo: customer.assignedTo,
        }}
      />
    </>
  );
}
