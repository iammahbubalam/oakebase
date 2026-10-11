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
