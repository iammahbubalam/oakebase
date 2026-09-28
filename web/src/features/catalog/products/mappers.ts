import type { LifecycleStatus } from "@/domain/lifecycle-status";
import type { components } from "@/generated/schema";

/** One product as the backend sends it — generated from the OpenAPI spec, never re-declared. */
export type ProductView = components["schemas"]["ProductView"];

/** The reference lists a product points into (see `reference.ts`), as plain options. */
type Option = { id: string; code: string; name: string };
type References = { units: Option[]; categories: Option[]; taxCodes?: Option[] };

/** Unit and category names by id, loaded once per list — never one request per row (rule D11). */
export type ProductLookups = { units: Record<string, string>; categories: Record<string, string> };

/**
 * One product as the list shows it. Only these columns reach the browser; the full `ProductView`
 * stays on the server (rule C7).
 */
export type ProductRow = {
  id: string;
  code: string;
  name: string;
  /** The base unit's code (`kg`, `pcs`), or `—` when the user may not read units. */
  unit: string;
  /** The category's name; `null` when the product has none. */
  category: string | null;
  status: LifecycleStatus;
};

export function toProductRow(view: ProductView, lookups: ProductLookups): ProductRow {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    unit: lookups.units[view.baseUomId] ?? "—",
    category: view.categoryId ? (lookups.categories[view.categoryId] ?? "—") : null,
    status: view.status,
  };
}

export function toLookups(references: References): ProductLookups {
  return {
    units: Object.fromEntries(references.units.map((u) => [u.id, u.code])),
    categories: Object.fromEntries(references.categories.map((c) => [c.id, c.name])),
  };
}

/** A product next to another: its parent, or one of its variants. */
export type ProductLink = { id: string; code: string; name: string; status: LifecycleStatus };

/** One product as the detail page shows it — every field it displays, names instead of ids. */
export type ProductDetail = {
  id: string;
  code: string;
  name: string;
  description: string | null;
  barcode: string | null;
  brand: string | null;
  manufacturer: string | null;
  countryOfOrigin: string | null;
  netWeight: string | null;
  packSize: string | null;
  category: string | null;
  unit: string;
  taxCode: string | null;
  batchTracked: boolean;
  shelfLifeDays: number | null;
  reorderPoint: string | null;
  attributes: Record<string, string>;
  status: LifecycleStatus;
  version: number;
  parent: ProductLink | null;
  variants: ProductLink[];
};

/** The display name for an id: `null` when there is no id, `—` when the user may not read the list. */
function nameOf(list: Option[] | undefined, id: string | null, show: (o: Option) => string): string | null {
  if (id === null) return null;
  const found = list?.find((o) => o.id === id);
  return found ? show(found) : "—";
}

export function toProductLink(view: ProductView): ProductLink {
  return { id: view.id, code: view.code, name: view.name, status: view.status };
}

export function toProductDetail(
  view: ProductView,
  references: References,
  parent: ProductView | null,
  variants: ProductView[],
): ProductDetail {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    description: view.description,
    barcode: view.barcode,
    brand: view.brand,
    manufacturer: view.manufacturer,
    countryOfOrigin: view.countryOfOrigin,
    netWeight: view.netWeight,
    packSize: view.packSize,
    category: nameOf(references.categories, view.categoryId, (o) => o.name),
    unit: nameOf(references.units, view.baseUomId, (o) => `${o.name} (${o.code})`) ?? "—",
    taxCode: nameOf(references.taxCodes, view.taxCodeId, (o) => `${o.name} (${o.code})`),
    batchTracked: view.batchTracked,
    shelfLifeDays: view.shelfLifeDays,
    reorderPoint: view.reorderPoint,
    attributes: Object.fromEntries(Object.entries(view.attributes ?? {}).map(([k, v]) => [k, String(v)])),
    status: view.status,
    version: view.version,
    parent: parent ? toProductLink(parent) : null,
    variants: variants.map(toProductLink),
  };
}

/** One unit conversion as the detail page shows it: `1 CRATE = 24 PCS`. */
export type ConversionRow = { id: string; from: string; to: string; factor: string };

/** `quantity in from × factor = quantity in to` (UomService.convert), so 1 from = factor to. */
export function toConversionRow(
  view: components["schemas"]["UomConversionView"],
  units: Option[],
): ConversionRow {
  const code = (id: string) => units.find((u) => u.id === id)?.code ?? "—";
  return { id: view.id, from: code(view.fromUomId), to: code(view.toUomId), factor: view.factor };
}

/** The product's selling price and the version to send back as `If-Match` when changing it. */
export type PriceShown = { amount: string; version: number };
