import "server-only";
import type { CursorPage } from "@/data/query/cursor-list";
import { unwrap } from "./server";

/**
 * Reads a cursor list to its end — for **pickers** (suppliers, products, units), which must offer every
 * option, never just the first page. Bounded: a list that does not end within `maxPages` pages
 * (5 000 rows at 200 a page) is a design problem for a `<select>`, and it fails loudly here instead of
 * silently hiding the rest.
 */
export async function allPages<T>(
  get: (cursor: string | undefined) => Promise<{ data?: CursorPage<T>; error?: unknown; response: Response }>,
  maxPages = 25,
): Promise<T[]> {
  const all: T[] = [];
  let cursor: string | undefined;
  for (let i = 0; i < maxPages; i++) {
    const page = await unwrap(get(cursor));
    all.push(...page.items);
    if (!page.nextCursor) return all;
    cursor = page.nextCursor;
  }
  throw new Error(`A picker list has more than ${maxPages} pages — it needs a search box, not a select.`);
}
