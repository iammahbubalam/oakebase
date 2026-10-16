import { HydrationBoundary } from "@tanstack/react-query";
import { PlusIcon } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { ErrorState } from "@/components/patterns/error-state.client";
import { FilterBar } from "@/components/patterns/filter-bar";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { SearchBox } from "@/components/patterns/search-box.client";
import { SelectFilter } from "@/components/patterns/select-filter.client";
import { buttonVariants } from "@/components/ui/button";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { TransfersTable } from "@/features/inventory";
import {
  TRANSFER_FILTERS,
  canOpenTransferAnywhere,
  canUseTransfersAnywhere,
  loadStockLocations,
  loadTransfersScreen,
} from "@/features/inventory/server";
import { orgPath } from "@/lib/url/org-path";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Stock transfers" };

const STATUS_OPTIONS = [
  { value: "REQUESTED", label: "Requested" },
  { value: "DISPATCHED", label: "On the way" },
  { value: "RECEIVED", label: "Received" },
  { value: "REJECTED", label: "Refused" },
  { value: "CANCELLED", label: "Cancelled" },
];

export default async function TransfersRoute({
  params,
  searchParams,
}: PageProps<"/[org]/inventory/transfers">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canUseTransfersAnywhere(session, organization.id)) {
    return <NoPermission what="stock transfers" />;
  }

  const filters = parseSearchParams(TRANSFER_FILTERS, raw);
  const [state, places] = await Promise.all([
    attempt(() => loadTransfersScreen(organization.id, filters)),
    attempt(() => loadStockLocations(organization.id)),
  ]);
  const placeOptions = places.ok
    ? places.data.map((p) => ({
        value: p.id,
        label: p.label,
      }))
    : [];

  return (
    <>
      <PageHeader
        title="Stock transfers"
        description="Stock moving between locations: asked for, sent, then confirmed on arrival."
        actions={
          canOpenTransferAnywhere(session, organization.id) ? (
            <Link
              href={orgPath(organization.slug, "/inventory/transfers/new")}
              className={buttonVariants({ size: "sm" })}
            >
              <PlusIcon data-icon="inline-start" />
              New transfer
            </Link>
          ) : null
        }
      />
      <FilterBar>
        <SearchBox label="Search transfers by number" placeholder="Transfer number" initial={filters.q} />
        <SelectFilter label="Status" param="status" value={filters.status} options={STATUS_OPTIONS} />
        <SelectFilter
          label="From"
          param="fromLocationId"
          value={filters.fromLocationId}
          options={placeOptions}
        />
        <SelectFilter label="To" param="toLocationId" value={filters.toLocationId} options={placeOptions} />
      </FilterBar>
      {state.ok ? (
        <HydrationBoundary state={state.data}>
          <TransfersTable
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
