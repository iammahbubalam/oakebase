import "server-only";
import { isApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import type { CursorPage } from "@/data/query/cursor-list";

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

/** Pages through a list to its end, up to a safety cap — only for small reference lists. */
async function allPages<T>(
  get: (cursor: string | undefined) => Promise<{ data?: CursorPage<T>; error?: unknown; response: Response }>,
  maxPages = 10,
): Promise<T[]> {
  const all: T[] = [];
  let cursor: string | undefined;
  for (let i = 0; i < maxPages; i++) {
    const page = await unwrap(get(cursor));
    all.push(...page.items);
    if (!page.nextCursor) break;
    cursor = page.nextCursor;
  }
  return all;
}

async function readable<T>(load: Promise<T[]>): Promise<T[]> {
  try {
    return await load;
  } catch (error) {
    if (isApiError(error) && error.category === "forbidden") return [];
    throw error;
  }
}
