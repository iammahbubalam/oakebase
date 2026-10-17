import { SearchBox } from "@/components/patterns/search-box.client";
import { SupplierFilter } from "@/features/supplier/server";
import { PlusIcon } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { HydrationBoundary } from "@tanstack/react-query";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { buttonVariants } from "@/components/ui/button";
import { orgPath } from "@/lib/url/org-path";
import { FilterBar } from "@/components/patterns/filter-bar";
import { PageHeader } from "@/components/patterns/page-header";
import { SelectFilter } from "@/components/patterns/select-filter.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { PO_STATUS, PurchaseOrdersTable } from "@/features/purchasing";
import {
  PO_FILTERS,
  canManagePurchasing,
  canReadPurchasing,
  loadPurchaseOrdersScreen,
} from "@/features/purchasing/server";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Purchase Orders" };

export default async function PurchaseOrdersRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/orders">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="viewing purchase orders" />;
  }

  const filters = parseSearchParams(PO_FILTERS, raw);
  const { status } = filters;
  const state = await attempt(() => loadPurchaseOrdersScreen(organization.id, filters));

  return (
    <>
      <PageHeader
        title="Purchase orders"
        description="What you have ordered from suppliers."
        actions={
          canManagePurchasing(session, organization.id) ? (
            <Link
              href={orgPath(organization.slug, "/purchasing/orders/new")}
              className={buttonVariants({ size: "sm" })}
            >
              <PlusIcon data-icon="inline-start" />
              New purchase order
            </Link>
          ) : null
        }
      />
      <FilterBar>
        <SearchBox label="Find a purchase order by number" placeholder="Order number" initial={filters.q} />
        <SupplierFilter session={session} organizationId={organization.id} value={filters.supplierId} />
        <SelectFilter
          label="Status"
          param="status"
          value={status}
          options={Object.entries(PO_STATUS).map(([value, meta]) => ({ value, label: meta.label }))}
        />
      </FilterBar>
      {state.ok ? (
        <HydrationBoundary state={state.data}>
          <PurchaseOrdersTable
            currency={organization.baseCurrency}
            timeZone={organization.timezone}
            organizationId={organization.id}
            orgSlug={organization.slug}
            filters={filters}
          />
        </HydrationBoundary>
      ) : (
        <ErrorState error={state.error} />
      )}
    </>
  );
}
