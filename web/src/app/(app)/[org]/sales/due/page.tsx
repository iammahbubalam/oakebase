import type { Metadata } from "next";
import { DateFilter } from "@/components/patterns/date-filter.client";
import { ErrorState } from "@/components/patterns/error-state.client";
import { FilterBar } from "@/components/patterns/filter-bar";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { todayDateString } from "@/domain/datetime";
import { DueDeliveries } from "@/features/sales";
import { canReadSales, canSellAnywhere, loadDueDeliveriesOn } from "@/features/sales/server";
import { dateParam } from "@/lib/url/filter-fields";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Due deliveries" };

export default async function DueDeliveriesRoute({ params, searchParams }: PageProps<"/[org]/sales/due">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSales(session, organization.id)) {
    return <NoPermission what="viewing due deliveries" />;
  }

  const { date: asked } = parseSearchParams({ date: dateParam() }, raw);
  const date = asked ?? todayDateString(organization.timezone);
  const due = await attempt(() => loadDueDeliveriesOn(organization.id, date));

  return (
    <>
      <PageHeader
        title="Due deliveries"
        description="Standing orders that fall on the chosen day. Prepare them as draft sales orders, then confirm and deliver as usual."
      />
      <FilterBar>
        <DateFilter label="Date" value={date} />
      </FilterBar>
      {due.ok ? (
        <DueDeliveries
          // A different day is a different list: remount so the ticked rows start fresh.
          key={date}
          organizationId={organization.id}
          orgSlug={organization.slug}
          date={date}
          deliveries={due.data}
          canPrepare={canSellAnywhere(session, organization.id)}
        />
      ) : (
        <ErrorState error={due.error} />
      )}
    </>
  );
}
