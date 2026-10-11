import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SupplierDetail } from "@/features/supplier";
import {
  canManageSuppliers,
  loadSupplier,
  loadSupplierAddresses,
  loadSupplierContacts,
} from "@/features/supplier/server";

export const metadata: Metadata = { title: "Supplier" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function SupplierRoute({ params }: PageProps<"/[org]/suppliers/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  const [supplier, addresses, contacts] = await Promise.all([
    attempt(() => loadSupplier(organization.id, id)),
    attempt(() => loadSupplierAddresses(id)),
    attempt(() => loadSupplierContacts(id)),
  ]);
  if (!supplier.ok) return <ErrorState error={supplier.error} />;
  return (
    <SupplierDetail
      supplier={supplier.data}
      organizationId={organization.id}
      orgSlug={organization.slug}
      canManage={canManageSuppliers(session, organization.id)}
      addresses={addresses.ok ? addresses.data : []}
      contacts={contacts.ok ? contacts.data : []}
    />
  );
}
