import "server-only";
import { isApiError } from "@/data/api/errors";
import { allPages } from "@/data/api/all-pages";
import { serverApi } from "@/data/api/server";

import type { ReferenceOption } from "./reference-option";

export type { ReferenceOption };

/** The lists a product refers to: units (global), categories (per organization), tax codes (global). */
export type ProductReferences = {
  units: ReferenceOption[];
  categories: ReferenceOption[];
  taxCodes: ReferenceOption[];
};

/**
 * Units, categories and tax codes in parallel. They are small reference lists, read whole (bounded).
 * A user who may not read one of them gets an empty list — the screen then shows dashes or
 * an empty select instead of failing.
 */
export async function loadProductReferences(organizationId: string): Promise<ProductReferences> {
  const [units, categories, taxCodes] = await Promise.all([
    readable(
      allPages((cursor) => serverApi.GET("/api/v1/uoms", { params: { query: { cursor, limit: 200 } } })),
    ),
    readable(
      allPages((cursor) =>
        serverApi.GET("/api/v1/categories", { params: { query: { organizationId, cursor, limit: 200 } } }),
      ),
    ),
    readable(
      allPages((cursor) => serverApi.GET("/api/v1/tax-codes", { params: { query: { cursor, limit: 200 } } })),
    ),
  ]);
  const option = (x: { id: string; code: string; name: string; status: string }): ReferenceOption => ({
    id: x.id,
    code: x.code,
    name: x.name,
    active: x.status === "ACTIVE",
  });
  return { units: units.map(option), categories: categories.map(option), taxCodes: taxCodes.map(option) };
}

async function readable<T>(load: Promise<T[]>): Promise<T[]> {
  try {
    return await load;
  } catch (error) {
    if (isApiError(error) && error.category === "forbidden") return [];
    throw error;
  }
}

/** An active product as a picker offers it: code, name and base unit (code), read whole. */
export type ProductOption = {
  id: string;
  code: string;
  name: string;
  baseUomId: string;
  unit: string;
  batchTracked: boolean;
};

export async function loadProductOptions(organizationId: string): Promise<ProductOption[]> {
  const [products, units] = await Promise.all([
    allPages((cursor) =>
      serverApi.GET("/api/v1/products", { params: { query: { organizationId, cursor, limit: 200 } } }),
    ),
    allPages((cursor) => serverApi.GET("/api/v1/uoms", { params: { query: { cursor, limit: 200 } } })),
  ]);
  const unitCode = new Map(units.map((u) => [u.id, u.code]));
  return products
    .filter((p) => p.status === "ACTIVE")
    .map((p) => ({
      id: p.id,
      code: p.code,
      name: p.name,
      baseUomId: p.baseUomId,
      unit: unitCode.get(p.baseUomId) ?? "—",
      batchTracked: p.batchTracked,
    }))
    .sort((a, b) => a.code.localeCompare(b.code));
}

/**
 * Every product, active or not, as a filter offers it — a ledger or report must find the movements of a
 * product that was archived since. A user who may not read products gets an empty list (the filter then
 * hides its product box) instead of a failed page.
 */
export async function loadProductFilterOptions(
  organizationId: string,
): Promise<{ id: string; label: string; keys: string[] }[]> {
  const products = await readable(
    allPages((cursor) =>
      serverApi.GET("/api/v1/products", { params: { query: { organizationId, cursor, limit: 200 } } }),
    ),
  );
  return products
    .map((p) => ({ id: p.id, label: `${p.code} — ${p.name}`, keys: [p.code] }))
    .sort((a, b) => a.label.localeCompare(b.label));
}

/** Every unit of measure (global, a short list), for the unit choice on document lines. */
export async function loadUnitOptions(): Promise<{ id: string; code: string }[]> {
  const units = await allPages((cursor) =>
    serverApi.GET("/api/v1/uoms", { params: { query: { cursor, limit: 200 } } }),
  );
  return units.map((u) => ({ id: u.id, code: u.code })).sort((a, b) => a.code.localeCompare(b.code));
}

/** A product's base unit: the unit every stock quantity and every follow-up document line is counted in. */
export type BaseUnit = { uomId: string; code: string };

/**
 * The base unit of each product, by product id, for a document's screens (the backend keeps line quantities in the
 * base unit, whatever unit the line was entered in). One read per distinct product plus the unit list. A product or
 * the units the user may not read are simply absent: the screen then shows the number without a unit code rather
 * than a wrong one.
 */
export async function loadBaseUnitsOf(productIds: readonly string[]): Promise<Map<string, BaseUnit>> {
  const ids = [...new Set(productIds)];
  if (ids.length === 0) return new Map();
  const [products, units] = await Promise.all([
    Promise.all(
      ids.map((id) =>
        readable(
          serverApi
            .GET("/api/v1/products/{id}", { params: { path: { id } } })
            .then((r) => (r.data ? [r.data] : [])),
        ),
      ),
    ),
    readable(
      allPages((cursor) => serverApi.GET("/api/v1/uoms", { params: { query: { cursor, limit: 200 } } })),
    ),
  ]);
  const code = new Map(units.map((u) => [u.id, u.code]));
  const result = new Map<string, BaseUnit>();
  for (const [product] of products) {
    const unit = product ? code.get(product.baseUomId) : undefined;
    if (product && unit) result.set(product.id, { uomId: product.baseUomId, code: unit });
  }
  return result;
}

/** `loadBaseUnitsOf`, reduced to the code by product id (what a detail screen needs to label quantities). */
export async function loadBaseUnitCodes(productIds: readonly string[]): Promise<Record<string, string>> {
  const units = await loadBaseUnitsOf(productIds);
  return Object.fromEntries([...units].map(([productId, unit]) => [productId, unit.code]));
}
