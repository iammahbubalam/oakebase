import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { CustomerForm, customerFormDefaults } from "@/features/customer";
import { canManageCustomers } from "@/features/customer/server";

export const metadata: Metadata = { title: "New customer" };

export default async function NewCustomerRoute({ params }: PageProps<"/[org]/customers/new">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;
  if (!canManageCustomers(session, organization.id)) return <NoPermission what="creating customers" />;
  return (
    <>
      <PageHeader
        title="New customer"
        description="Code is fixed once saved; the stage moves on afterwards."
      />
      <CustomerForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        currency={organization.baseCurrency}
        defaults={customerFormDefaults()}
      />
    </>
  );
}
