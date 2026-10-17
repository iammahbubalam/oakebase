import type { Metadata } from "next";
import { DateFilter } from "@/components/patterns/date-filter.client";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { FilterBar } from "@/components/patterns/filter-bar";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { PlaceFilters } from "@/components/patterns/place-filters";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { addDays, todayDateString } from "@/domain/datetime";
import { DemandTable, PrepareDrafts } from "@/features/sales";
import {
  DEMAND_FILTERS,
  canReadSales,
  canSellAnywhere,
  demandSummary,
  loadDemand,
  loadDueDeliveriesOn,
  pendingTemplateIds,
} from "@/features/sales/server";
import {
  loadLocationOptions,
  loadOrgUnitOptions,
  locationFilterOptions,
  orgUnitFilterOptions,
} from "@/features/organization/server";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Next-day demand" };

export default async function DemandRoute({ params, searchParams }: PageProps<"/[org]/sales/demand">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSales(session, organization.id)) {
    return <NoPermission what="viewing next-day demand" />;
  }

  const filters = parseSearchParams(DEMAND_FILTERS, raw);
  // Planning looks ahead: with no day in the address, it is tomorrow in the organization's own day.
  const date = filters.date ?? addDays(todayDateString(organization.timezone), 1);
  const canPrepare = canSellAnywhere(session, organization.id);
  const [demand, due, places, orgUnits] = await Promise.all([
    attempt(() => loadDemand(organization.id, date, filters)),
    canPrepare ? attempt(() => loadDueDeliveriesOn(organization.id, date)) : Promise.resolve(null),
    attempt(() => loadLocationOptions(organization.id)),
    attempt(() => loadOrgUnitOptions(organization.id)),
  ]);
  // "Prepare" covers what is due and has no draft yet; narrowing to one place narrows it too.
  const pending = due?.ok
    ? pendingTemplateIds(
        due.data.filter((delivery) => !filters.locationId || delivery.locationId === filters.locationId),
      )
    : [];

  return (
    <>
      <PageHeader
        title="Next-day demand"
        description="What is wanted on a day, by place and product, against what is on the shelf. Advice from what is known now — the real checks happen when an order is confirmed."
        actions={<PrepareDrafts organizationId={organization.id} date={date} templateIds={pending} />}
      />
      <FilterBar>
        <DateFilter label="Day" value={date} />
        <PlaceFilters
          places={places.ok ? locationFilterOptions(places.data) : []}
          orgUnits={orgUnits.ok ? orgUnitFilterOptions(orgUnits.data) : []}
          locationId={filters.locationId}
          orgUnitId={filters.orgUnitId}
        />
      </FilterBar>
      {demand.ok ? (
        demand.data.rows.length === 0 ? (
          <EmptyState title="Nothing is wanted on this day">
            No standing order falls on it and no order is for it, at the places you can see.
          </EmptyState>
        ) : (
          <div className="space-y-4">
            <p className="text-sm text-muted-foreground">
              {summaryText(demandSummary(demand.data))} · as of{" "}
              <DateTimeText instant={demand.data.generatedAt} timeZone={organization.timezone} />
            </p>
            <DemandTable demand={demand.data} />
          </div>
        )
      ) : (
        <ErrorState error={demand.error} />
      )}
    </>
  );
}

function summaryText(summary: { products: number; places: number; shortProducts: number }): string {
  const products = summary.products === 1 ? "1 product" : `${summary.products} products`;
  const places = summary.places === 1 ? "1 place" : `${summary.places} places`;
  const short =
    summary.shortProducts === 0
      ? "nothing short"
      : summary.shortProducts === 1
        ? "1 product short"
        : `${summary.shortProducts} products short`;
  return `${products} across ${places} · ${short}`;
}
