import { ArchiveIcon } from "lucide-react";
import Link from "next/link";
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
        <Section title="Identity">
          <Field label="Code" value={product.code} mono />
          <Field label="Name" value={product.name} />
          <Field label="Barcode" value={product.barcode} mono />
          <Field label="Brand" value={product.brand} />
          <Field label="Manufacturer" value={product.manufacturer} />
          <Field label="Country of origin" value={product.countryOfOrigin} />
        </Section>
        <Section title="Classification">
          <Field label="Base unit" value={product.unit} />
          <Field label="Category" value={product.category} />
          <Field label="Tax code" value={product.taxCode} />
          <Field label="Net weight" value={product.netWeight} />
          <Field label="Pack size" value={product.packSize} />
        </Section>
        <Section title="Stock settings">
          <Field
            label="Batch tracked"
            value={product.batchTracked ? "Yes — stock is kept per batch" : "No"}
          />
          <Field
            label="Shelf life"
            value={
              product.shelfLifeDays === null
                ? null
                : `${product.shelfLifeDays} day${product.shelfLifeDays === 1 ? "" : "s"}`
            }
          />
          <Field
            label="Reorder point"
            value={product.reorderPoint ? formatQuantity(product.reorderPoint) : null}
          />
        </Section>
        <Section title="Variants">
          {product.parent && (
            <Field label="Variant of" value={<ProductLinkText link={product.parent} orgSlug={orgSlug} />} />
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
        </Section>
        {Object.keys(product.attributes).length > 0 && (
          <Section title="Attributes">
            {Object.entries(product.attributes).map(([key, value]) => (
              <Field key={key} label={key} value={value} />
            ))}
          </Section>
        )}
      </div>
      {children && <div className="mt-6 grid gap-6 lg:grid-cols-2">{children}</div>}
    </>
  );
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <section className="rounded-lg border p-4">
      <h2 className="mb-3 text-sm font-semibold">{title}</h2>
      <dl className="divide-y">{children}</dl>
    </section>
  );
}

function Field({ label, value, mono }: { label: string; value: React.ReactNode; mono?: boolean }) {
  return (
    <div className="grid grid-cols-[10rem_1fr] gap-2 py-1.5 text-sm">
      <dt className="text-muted-foreground">{label}</dt>
      {value === null || value === "" ? (
        <dd className="text-muted-foreground">—</dd>
      ) : (
        <dd className={mono ? "font-mono text-xs leading-5" : undefined}>{value}</dd>
      )}
    </div>
  );
}

function ProductLinkText({ link, orgSlug }: { link: ProductLink; orgSlug: string }) {
  return (
    <Link href={orgPath(orgSlug, `/catalog/products/${link.id}`)} className="hover:underline">
      <span className="font-mono text-xs">{link.code}</span> {link.name}
    </Link>
  );
}
