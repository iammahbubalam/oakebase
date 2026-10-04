import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { can, canAnywhere } from "@/domain/access";
import { Permission } from "@/generated/permissions";
import { CompanyPage } from "@/features/organization";
import { canManageCompany, loadCompany } from "@/features/organization/server";

export const metadata: Metadata = { title: "Organization" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function OrganizationRoute({ params }: PageProps<"/[org]/organization">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;
  const scope = { type: "ORGANIZATION", id: organization.id } as const;

  // Branch or warehouse staff may not read the organization record itself; they still get the links.
  const company = can(session, Permission.ORGANIZATION_READ, scope)
    ? await attempt(() => loadCompany(organization.id))
    : null;
  if (company && !company.ok) return <ErrorState error={company.error} />;

  return (
    <CompanyPage
      company={company?.data ?? null}
      orgSlug={organization.slug}
      canManage={canManageCompany(session, organization.id)}
      links={{
        branches: canAnywhere(session, Permission.ORGANIZATION_BRANCH_READ, organization.id),
        warehouses: canAnywhere(session, Permission.ORGANIZATION_WAREHOUSE_READ, organization.id),
      }}
    />
  );
}
