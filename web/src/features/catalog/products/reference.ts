import "server-only";
import { isApiError } from "@/data/api/errors";
import { allPages } from "@/data/api/all-pages";
import { serverApi, unwrap } from "@/data/api/server";
import { toProductPick, type ProductPick } from "./pick";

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

/**
 * The one product a form or filter already stands for (`?productId=` in the URL, a prefilled line), as the picker shows it —
 * one read, not a list. Unknown, another organization's or not readable by this person → `undefined`: the picker then
 * starts empty rather than showing an id.
 */
export async function loadProductPick(
  organizationId: string,
  id: string,
  units: readonly { id: string; code: string }[],
): Promise<ProductPick | undefined> {
  try {
    const view = await unwrap(serverApi.GET("/api/v1/products/{id}", { params: { path: { id } } }));
    if (view.organizationId !== organizationId) return undefined; // another organization's product is "not found" (rule F5)
    return toProductPick(view, units);
  } catch (error) {
    if (isApiError(error) && (error.category === "not_found" || error.category === "forbidden"))
      return undefined;
    throw error;
  }
}

/** Every unit of measure (global, a short list), for the unit choice on document lines. */
export async function loadUnitOptions(): Promise<{ id: string; code: string }[]> {
  const units = await allPages((cursor) =>
    serverApi.GET("/api/v1/uoms", { params: { query: { cursor, limit: 200 } } }),
  );
  return units.map((u) => ({ id: u.id, code: u.code })).sort((a, b) => a.code.localeCompare(b.code));
}

/**
 * Which of these products are batch-tracked, by one read per distinct product (a document with N lines never needs the whole
 * catalog). A product the person may not read is simply not in the set.
 */
export async function loadBatchTrackedIds(productIds: readonly string[]): Promise<Set<string>> {
  const ids = [...new Set(productIds)];
  const products = await Promise.all(
    ids.map((id) =>
      readable(
        serverApi
          .GET("/api/v1/products/{id}", { params: { path: { id } } })
          .then((r) => (r.data ? [r.data] : [])),
      ),
    ),
  );
  return new Set(
    products
      .flat()
      .filter((p) => p.batchTracked)
      .map((p) => p.id),
  );
}
