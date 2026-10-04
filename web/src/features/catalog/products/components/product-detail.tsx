import { ArchiveIcon } from "lucide-react";
import Link from "next/link";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { formatQuantity } from "@/domain/quantity";
import { orgPath } from "@/lib/url/org-path";
import type { ProductDetail as Detail, ProductLink } from "../mappers";

/**
 * One product (W-028). Server-rendered; `actions` are the buttons the user may use (client leaves,
 * decided by the page), `sections` further server sections (conversions, price).
 */
export function ProductDetail({
  product,
  orgSlug,
  actions,
  children,
}: {
  product: Detail;
  orgSlug: string;
  actions?: React.ReactNode;
  children?: React.ReactNode;
}) {
  const archived = product.status === "ARCHIVED";
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/catalog/products")} className="hover:underline">
          Products
        </Link>
        <span aria-hidden> / </span>
        <span className="font-mono text-xs">{product.code}</span>
      </nav>
      <PageHeader title={product.name} description={product.description ?? undefined} actions={actions} />
      <div className="-mt-4 mb-6 flex items-center gap-2">
        <span className="font-mono text-sm">{product.code}</span>
        <StatusBadge {...LIFECYCLE_STATUS[product.status]} />
      </div>

      {archived && (
        <div
          role="status"
          className="mb-6 flex items-center gap-2 rounded-lg bg-status-neutral px-4 py-3 text-sm text-status-neutral-foreground"
        >
          <ArchiveIcon className="size-4" aria-hidden />
          This product is archived: it cannot be used on new documents or edited until it is activated again.
        </div>
      )}

      <div className="grid gap-6 lg:grid-cols-2">
        <DetailSection title="Identity">
          <DetailField label="Code" value={product.code} mono />
          <DetailField label="Name" value={product.name} />
          <DetailField label="Barcode" value={product.barcode} mono />
          <DetailField label="Brand" value={product.brand} />
          <DetailField label="Manufacturer" value={product.manufacturer} />
          <DetailField label="Country of origin" value={product.countryOfOrigin} />
        </DetailSection>
        <DetailSection title="Classification">
          <DetailField label="Base unit" value={product.unit} />
          <DetailField label="Category" value={product.category} />
          <DetailField label="Tax code" value={product.taxCode} />
          <DetailField label="Net weight" value={product.netWeight} />
          <DetailField label="Pack size" value={product.packSize} />
        </DetailSection>
        <DetailSection title="Stock settings">
          <DetailField
            label="Batch tracked"
            value={product.batchTracked ? "Yes — stock is kept per batch" : "No"}
          />
          <DetailField
            label="Shelf life"
            value={
              product.shelfLifeDays === null
                ? null
                : `${product.shelfLifeDays} day${product.shelfLifeDays === 1 ? "" : "s"}`
            }
          />
          <DetailField
            label="Reorder point"
            value={product.reorderPoint ? formatQuantity(product.reorderPoint) : null}
          />
        </DetailSection>
        <DetailSection title="Variants">
          {product.parent && (
            <DetailField
              label="Variant of"
              value={<ProductLinkText link={product.parent} orgSlug={orgSlug} />}
            />
          )}
          {product.variants.length > 0 ? (
            <div className="py-1">
              <dt className="sr-only">Variants</dt>
              <dd>
                <ul className="space-y-1">
                  {product.variants.map((v) => (
                    <li key={v.id} className="flex items-center gap-2">
                      <ProductLinkText link={v} orgSlug={orgSlug} />
                      {v.status === "ARCHIVED" && <StatusBadge {...LIFECYCLE_STATUS.ARCHIVED} />}
                    </li>
                  ))}
                </ul>
              </dd>
            </div>
          ) : (
            !product.parent && <p className="text-sm text-muted-foreground">No variants.</p>
          )}
        </DetailSection>
        {Object.keys(product.attributes).length > 0 && (
          <DetailSection title="Attributes">
            {Object.entries(product.attributes).map(([key, value]) => (
              <DetailField key={key} label={key} value={value} />
            ))}
          </DetailSection>
        )}
      </div>
      {children && <div className="mt-6 grid gap-6 lg:grid-cols-2">{children}</div>}
    </>
  );
}

function ProductLinkText({ link, orgSlug }: { link: ProductLink; orgSlug: string }) {
  return (
    <Link href={orgPath(orgSlug, `/catalog/products/${link.id}`)} className="hover:underline">
      <span className="font-mono text-xs">{link.code}</span> {link.name}
    </Link>
  );
}
