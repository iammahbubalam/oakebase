import { ArchiveIcon, PencilIcon, StarIcon } from "lucide-react";
import Link from "next/link";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Badge } from "@/components/ui/badge";
import { buttonVariants } from "@/components/ui/button";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { orgPath } from "@/lib/url/org-path";
import {
  MOBILE_BANKING_PROVIDER_LABELS,
  PAYMENT_METHOD_LABELS,
  SUPPLIER_KIND_LABELS,
  type SupplierAddressRow,
  type SupplierContactRow,
  type SupplierDetail as Detail,
} from "../mappers";
import { SupplierActions } from "./supplier-actions.client";
import { SupplierAddresses } from "./supplier-addresses";
import { SupplierContacts } from "./supplier-contacts";

export function SupplierDetail({
  supplier,
  organizationId,
  orgSlug,
  canManage,
  addresses = [],
  contacts = [],
}: {
  supplier: Detail;
  organizationId: string;
  orgSlug: string;
  canManage: boolean;
  addresses?: SupplierAddressRow[];
  contacts?: SupplierContactRow[];
}) {
  const archived = supplier.status === "ARCHIVED";
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/suppliers")} className="hover:underline">
          Suppliers
        </Link>
        <span aria-hidden> / </span>
        <span className="font-mono text-xs">{supplier.code}</span>
      </nav>
      <PageHeader
        title={supplier.name}
        actions={
          <div className="flex items-center gap-2">
            <Link
              href={orgPath(orgSlug, `/suppliers/${supplier.id}/statement`)}
              className={buttonVariants({ size: "sm", variant: "outline" })}
            >
              Statement
            </Link>
            {canManage && !archived ? (
              <Link
                href={orgPath(orgSlug, `/suppliers/${supplier.id}/edit`)}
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
        <span className="font-mono text-sm">{supplier.code}</span>
        <Badge variant="outline">
          {SUPPLIER_KIND_LABELS[supplier.supplierKind] ?? supplier.supplierKind}
        </Badge>
        {supplier.preferred && (
          <Badge variant="secondary">
            <StarIcon className="mr-1 size-3 fill-amber-500 text-amber-500" aria-hidden />
            Preferred
          </Badge>
        )}
        <StatusBadge {...LIFECYCLE_STATUS[supplier.status]} />
      </div>
      {canManage && (
        <div className="mb-6">
          <SupplierActions
            organizationId={organizationId}
            supplier={{
              id: supplier.id,
              code: supplier.code,
              name: supplier.name,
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
          This supplier is archived: they cannot be ordered from or edited until activated again.
        </div>
      )}

      <div className="grid gap-6 lg:grid-cols-2">
        <DetailSection title="Identity">
          <DetailField label="Code" value={supplier.code} mono />
          <DetailField label="Name" value={supplier.name} />
          <DetailField label="Legal name" value={supplier.legalName} />
          <DetailField
            label="Kind"
            value={SUPPLIER_KIND_LABELS[supplier.supplierKind] ?? supplier.supplierKind}
          />
          <DetailField label="Category" value={supplier.category} />
          <DetailField
            label="Website"
            value={
              supplier.website ? (
                <a
                  href={supplier.website}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="hover:underline"
                >
                  {supplier.website}
                </a>
              ) : null
            }
          />
        </DetailSection>

        <DetailSection title="Statutory & Tax">
          <DetailField label="BIN" value={supplier.bin} mono />
          <DetailField label="TIN" value={supplier.tin} mono />
          <DetailField label="Trade license no" value={supplier.tradeLicenseNo} mono />
          <DetailField label="National ID" value={supplier.nationalId} mono />
        </DetailSection>

        <DetailSection title="Commercial terms">
          <DetailField
            label="Payment terms"
            value={
              supplier.paymentTermsDays === null
                ? null
                : supplier.paymentTermsDays === 0
                  ? "Cash on delivery"
                  : `${supplier.paymentTermsDays} days`
            }
          />
          <DetailField
            label="Lead time"
            value={supplier.leadTimeDays === null ? null : `${supplier.leadTimeDays} days`}
          />
          <DetailField label="Preferred" value={supplier.preferred ? "Yes" : "No"} />
        </DetailSection>

        <DetailSection title="Settlement">
          <DetailField
            label="Payment method"
            value={
              supplier.preferredPaymentMethod ? PAYMENT_METHOD_LABELS[supplier.preferredPaymentMethod] : null
            }
          />
          <DetailField label="Bank name" value={supplier.bankName} />
          <DetailField label="Bank branch" value={supplier.bankBranch} />
          <DetailField label="Bank account number" value={supplier.bankAccountNumber} mono />
          <DetailField label="Bank routing number" value={supplier.bankRoutingNumber} mono />
          <DetailField
            label="Mobile banking provider"
            value={
              supplier.mobileBankingProvider
                ? MOBILE_BANKING_PROVIDER_LABELS[supplier.mobileBankingProvider]
                : null
            }
          />
          <DetailField label="Mobile banking number" value={supplier.mobileBankingNumber} mono />
        </DetailSection>

        <DetailSection title="Notes" className="lg:col-span-2" plain>
          <p className="py-1.5 text-sm whitespace-pre-line">
            {supplier.notes ?? <span className="text-muted-foreground">No notes.</span>}
          </p>
        </DetailSection>
      </div>

      <div className="mt-6 grid gap-6 lg:grid-cols-2">
        <SupplierAddresses
          organizationId={organizationId}
          supplierId={supplier.id}
          addresses={addresses}
          canManage={canManage}
          archived={archived}
        />
        <SupplierContacts
          organizationId={organizationId}
          supplierId={supplier.id}
          contacts={contacts}
          canManage={canManage}
          archived={archived}
        />
      </div>
    </>
  );
}
