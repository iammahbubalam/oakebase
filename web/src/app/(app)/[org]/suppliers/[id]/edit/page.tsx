import type { Metadata } from "next";
import { isUuid } from "@/lib/url/ids";
import { redirect, notFound } from "next/navigation";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SupplierForm } from "@/features/supplier";
import { canManageSuppliers, loadSupplier } from "@/features/supplier/server";
import { orgPath } from "@/lib/url/org-path";

export const metadata: Metadata = { title: "Edit supplier" };

export default async function EditSupplierRoute({ params }: PageProps<"/[org]/suppliers/[id]/edit">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;
  if (!canManageSuppliers(session, organization.id)) return <NoPermission what="editing suppliers" />;

  const loaded = await attempt(() => loadSupplier(organization.id, id));
  if (!loaded.ok) return <ErrorState error={loaded.error} />;
  const supplier = loaded.data;
  // An archived supplier cannot be modified: back to its page, which offers Activate.
  if (supplier.status === "ARCHIVED") redirect(orgPath(organization.slug, `/suppliers/${supplier.id}`));
  return <SupplierForm organizationId={organization.id} orgSlug={organization.slug} initial={supplier} />;
}
