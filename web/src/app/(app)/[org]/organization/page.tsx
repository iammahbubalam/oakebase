import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { can } from "@/domain/access";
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

  // Staff with grants at one place may not read the organization record itself; they simply see no company details.
  const company = can(session, Permission.ORGANIZATION_READ, scope)
    ? await attempt(() => loadCompany(organization.id))
    : null;
  if (company && !company.ok) return <ErrorState error={company.error} />;

  return (
    <CompanyPage company={company?.data ?? null} canManage={canManageCompany(session, organization.id)} />
  );
}
