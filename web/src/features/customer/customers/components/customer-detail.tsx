import type { DehydratedState } from "@tanstack/react-query";
import { ArchiveIcon, PencilIcon } from "lucide-react";
import Link from "next/link";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { MoneyText } from "@/components/patterns/money-text";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { buttonVariants } from "@/components/ui/button";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { orgPath } from "@/lib/url/org-path";
import type { CustomerAddressRow, CustomerContactRow, CustomerDetail as Detail } from "../mappers";
import { CUSTOMER_SOURCE, CUSTOMER_STAGE, PRICE_CATEGORY } from "../stage";
import { CustomerActions } from "./customer-actions.client";
import { CustomerAddresses } from "./customer-addresses";
import { CustomerContacts } from "./customer-contacts";
import { CustomerInteractions } from "./customer-interactions";

/** One customer (W-040, W-041, W-042): identity, commercial terms, pipeline, notes — and the commands they may use. */
export function CustomerDetail({
  customer,
  organizationId,
  orgSlug,
  currency,
  timeZone,
  canManage,
  canLocate = canManage,
  canViewStatement = false,
  addresses = [],
  contacts = [],
  interactionsState,
}: {
  customer: Detail;
  organizationId: string;
  orgSlug: string;
  currency: string | null;
  timeZone: string | null;
  canManage: boolean;
  /** The user may set or clear an address's place on the map (`CUSTOMER.LOCATE`, or `CUSTOMER.MANAGE`). */
  canLocate?: boolean;
  /** The user may read the customer's money documents: offer the statement. */
  canViewStatement?: boolean;
  addresses?: CustomerAddressRow[];
  contacts?: CustomerContactRow[];
  interactionsState?: DehydratedState;
}) {
  const archived = customer.status === "ARCHIVED";
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/customers")} className="hover:underline">
          Customers
        </Link>
        <span aria-hidden> / </span>
        <span className="font-mono text-xs">{customer.code}</span>
      </nav>
      <PageHeader
        title={customer.name}
        actions={
          <div className="flex items-center gap-2">
            {canViewStatement && (
              <Link
                href={orgPath(orgSlug, `/customers/${customer.id}/statement`)}
                className={buttonVariants({ size: "sm", variant: "outline" })}
              >
                Statement
              </Link>
            )}
            {canViewStatement && (
              <Link
                href={orgPath(orgSlug, `/customers/${customer.id}/prices`)}
                className={buttonVariants({ size: "sm", variant: "outline" })}
              >
                Prices
              </Link>
            )}
            {canViewStatement && (
              <Link
                href={orgPath(orgSlug, `/customers/${customer.id}/standing-order`)}
                className={buttonVariants({ size: "sm", variant: "outline" })}
              >
                Standing order
              </Link>
            )}
            {canManage && !archived ? (
              <Link
                href={orgPath(orgSlug, `/customers/${customer.id}/edit`)}
                className={buttonVariants({ size: "sm", variant: "outline" })}
              >
                <PencilIcon data-icon="inline-start" />
                Edit
              </Link>
            ) : null}
          </div>
        }
      />
      <div className="-mt-4 mb-4 flex items-center gap-2">
        <span className="font-mono text-sm">{customer.code}</span>
        <StatusBadge {...CUSTOMER_STAGE[customer.stage]} />
        {archived && <StatusBadge {...LIFECYCLE_STATUS.ARCHIVED} />}
      </div>
      {canManage && (
        <div className="mb-6">
          <CustomerActions
            organizationId={organizationId}
            customer={{
              id: customer.id,
              code: customer.code,
              name: customer.name,
              stage: customer.stage,
              archived,
            }}
          />
        </div>
      )}
      {archived && (
        <div
          role="status"
          className="mb-6 flex items-center gap-2 rounded-lg bg-status-neutral px-4 py-3 text-sm text-status-neutral-foreground"
        >
          <ArchiveIcon className="size-4" aria-hidden />
          This customer is archived: they cannot be sold to or edited until activated again.
        </div>
      )}

      <div className="grid gap-6 lg:grid-cols-2">
        <DetailSection title="Identity">
          <DetailField label="Code" value={customer.code} mono />
          <DetailField label="Name" value={customer.name} />
          <DetailField label="Legal name" value={customer.legalName} />
          <DetailField label="BIN" value={customer.bin} mono />
          <DetailField label="Phone" value={customer.phone} mono />
        </DetailSection>
        <DetailSection title="Commercial terms">
          <DetailField
            label="Price list"
            value={customer.priceCategory ? PRICE_CATEGORY[customer.priceCategory] : null}
          />
          <DetailField
            label="Credit limit"
            value={
              customer.creditLimit ? (
                <MoneyText amount={customer.creditLimit} currency={currency} />
              ) : (
                "No limit"
              )
            }
          />
          <DetailField
            label="Payment terms"
            value={
              customer.paymentTermsDays === null
                ? null
                : customer.paymentTermsDays === 0
                  ? "Cash on delivery"
                  : `${customer.paymentTermsDays} days`
            }
          />
        </DetailSection>
        <DetailSection title="Pipeline">
          <DetailField label="Stage" value={CUSTOMER_STAGE[customer.stage].label} />
          <DetailField label="Source" value={CUSTOMER_SOURCE[customer.source]} />
          <DetailField label="Segment" value={customer.category} />
          <DetailField
            label="Became a customer"
            value={
              customer.convertedAt ? (
                <DateTimeText instant={customer.convertedAt} timeZone={timeZone} />
              ) : null
            }
          />
          <DetailField label="External reference" value={customer.externalReference} mono />
        </DetailSection>
        <DetailSection title="Notes" plain>
          <p className="py-1.5 text-sm whitespace-pre-line">
            {customer.notes ?? <span className="text-muted-foreground">No notes.</span>}
          </p>
        </DetailSection>
      </div>

      <div className="mt-6 grid gap-6 lg:grid-cols-2">
        <CustomerAddresses
          organizationId={organizationId}
          customerId={customer.id}
          addresses={addresses}
          canManage={canManage}
          canLocate={canLocate}
          archived={archived}
        />
        <CustomerContacts
          organizationId={organizationId}
          customerId={customer.id}
          contacts={contacts}
          canManage={canManage}
          archived={archived}
        />
      </div>

      <div className="mt-6">
        <CustomerInteractions
          organizationId={organizationId}
          customerId={customer.id}
          timeZone={timeZone}
          canManage={canManage}
          archived={archived}
          state={interactionsState}
        />
      </div>
    </>
  );
}
