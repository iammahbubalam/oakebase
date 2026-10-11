import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import Link from "next/link";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { loadProductOptions } from "@/features/catalog/server";
import { loadCustomer } from "@/features/customer/server";
import { CustomerPriceForm, PriceHistory } from "@/features/sales";
import { canManagePrices, canReadSalesFinance, loadCustomerPrices } from "@/features/sales/server";
import { orgPath } from "@/lib/url/org-path";

export const metadata: Metadata = { title: "Customer Prices" };

export default async function CustomerPricesRoute({ params }: PageProps<"/[org]/customers/[id]/prices">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSalesFinance(session, organization.id)) {
    return <NoPermission what="viewing customer prices" />;
  }

  const canSet = canManagePrices(session, organization.id);
  const [customer, prices, products] = await Promise.all([
    attempt(() => loadCustomer(organization.id, id)),
    attempt(() => loadCustomerPrices(organization.id, id)),
    canSet ? attempt(() => loadProductOptions(organization.id)) : Promise.resolve(null),
  ]);
  if (!customer.ok) return <ErrorState error={customer.error} />;

  return (
    <div className="space-y-6">
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(organization.slug, "/customers")} className="hover:underline">
          Customers
        </Link>
        <span aria-hidden> / </span>
        <Link href={orgPath(organization.slug, `/customers/${customer.data.id}`)} className="hover:underline">
          {customer.data.name}
        </Link>
        <span aria-hidden> / </span>
        <span>Prices</span>
      </nav>

      <PageHeader
        title={`Prices: ${customer.data.name}`}
        description="What this customer pays, by product. Sales orders pre-fill from the price in force; a product without one uses the list price."
      />

      {prices.ok ? (
        <PriceHistory
          rows={prices.data}
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
        />
      ) : (
        <ErrorState error={prices.error} />
      )}

      {canSet &&
        (products?.ok ? (
          <CustomerPriceForm
            organizationId={organization.id}
            customerId={customer.data.id}
            timeZone={organization.timezone}
            products={products.data}
          />
        ) : (
          products && <ErrorState error={products.error} />
        ))}
    </div>
  );
}
