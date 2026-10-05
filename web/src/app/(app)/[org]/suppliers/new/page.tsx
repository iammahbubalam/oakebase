import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SupplierForm } from "@/features/supplier";
import { canManageSuppliers } from "@/features/supplier/server";

export const metadata: Metadata = { title: "New supplier" };

export default async function NewSupplierRoute({ params }: PageProps<"/[org]/suppliers/new">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;
  if (!canManageSuppliers(session, organization.id)) return <NoPermission what="creating suppliers" />;
  return <SupplierForm organizationId={organization.id} orgSlug={organization.slug} />;
}
