import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { can } from "@/domain/access";
import { Permission } from "@/generated/permissions";
import { MapPinIcon, NetworkIcon, TagsIcon } from "lucide-react";
import { HubGrid, type HubCard } from "@/components/patterns/hub-grid";
import { CompanyPage } from "@/features/organization";
import {
  canManageCompany,
  canReadLocations,
  canReadLocationTypes,
  canReadOrgUnits,
  loadCompany,
} from "@/features/organization/server";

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

  const cards: HubCard[] = [
    ...(canReadLocations(session, organization.id)
      ? [
          {
            href: "/organization/locations",
            title: "Locations",
            description: "Shops, warehouses and the rooms inside them — what each can do.",
            icon: MapPinIcon,
          },
        ]
      : []),
    ...(canReadOrgUnits(session, organization.id)
      ? [
          {
            href: "/organization/org-units",
            title: "Org units",
            description: "Who is responsible for which places: regions, areas, branches.",
            icon: NetworkIcon,
          },
        ]
      : []),
    ...(canReadLocationTypes(session, organization.id)
      ? [
          {
            href: "/organization/location-types",
            title: "Location types",
            description: "The kinds of place, and what a new place of each kind starts able to do.",
            icon: TagsIcon,
          },
        ]
      : []),
  ];

  return (
    <>
      <CompanyPage company={company?.data ?? null} canManage={canManageCompany(session, organization.id)} />
      {cards.length > 0 && <HubGrid orgSlug={organization.slug} cards={cards} what="the organization" />}
    </>
  );
}
