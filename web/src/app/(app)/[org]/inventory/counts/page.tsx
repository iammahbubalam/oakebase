import { HydrationBoundary } from "@tanstack/react-query";
import { PlusIcon } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { ErrorState } from "@/components/patterns/error-state.client";
import { FilterBar } from "@/components/patterns/filter-bar";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { SelectFilter } from "@/components/patterns/select-filter.client";
import { buttonVariants } from "@/components/ui/button";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { CountsTable } from "@/features/inventory";
import {
  COUNT_FILTERS,
  canCountAnywhere,
  canUseCountsAnywhere,
  loadCountsScreen,
  loadStockLocations,
} from "@/features/inventory/server";
import { orgPath } from "@/lib/url/org-path";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Stock counts" };

const STATUS_OPTIONS = [
  { value: "DRAFT", label: "Counting" },
  { value: "POSTED", label: "Posted" },
  { value: "CANCELLED", label: "Cancelled" },
];

export default async function CountsRoute({ params, searchParams }: PageProps<"/[org]/inventory/counts">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canUseCountsAnywhere(session, organization.id)) return <NoPermission what="stock counts" />;

  const filters = parseSearchParams(COUNT_FILTERS, raw);
  const [state, places] = await Promise.all([
    attempt(() => loadCountsScreen(organization.id, filters)),
    attempt(() => loadStockLocations(organization.id)),
  ]);

  return (
    <>
      <PageHeader
        title="Stock counts"
        description="Check a place's shelves against the books; posting corrects the books to what was counted."
        actions={
          canCountAnywhere(session, organization.id) ? (
            <Link
              href={orgPath(organization.slug, "/inventory/counts/new")}
              className={buttonVariants({ size: "sm" })}
            >
              <PlusIcon data-icon="inline-start" />
              New count
            </Link>
          ) : null
        }
      />
      <FilterBar>
        <SelectFilter label="Status" param="status" value={filters.status} options={STATUS_OPTIONS} />
        <SelectFilter
          label="Place"
          param="locationId"
          value={filters.locationId}
          options={places.ok ? places.data.map((p) => ({ value: p.id, label: p.label })) : []}
        />
      </FilterBar>
      {state.ok ? (
        <HydrationBoundary state={state.data}>
          <CountsTable
            organizationId={organization.id}
            orgSlug={organization.slug}
            timeZone={organization.timezone}
            filters={filters}
          />
        </HydrationBoundary>
      ) : (
        <ErrorState error={state.error} />
      )}
    </>
  );
}
