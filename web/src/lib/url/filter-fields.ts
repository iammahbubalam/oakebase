import * as z from "zod/mini";
import { endOfDayInstant, isCalendarDate, startOfDayInstant } from "@/domain/datetime";
import { isUuid } from "./ids";

/**
 * Building blocks for a page's URL parameters (rule D4). Each is optional and **strict**: anything
 * that is not what the backend accepts reads as "not set", so a mistyped link shows the unfiltered
 * page instead of the backend's 400. Use with `parseSearchParams`.
 */

/** An entity id (UUID). Not an existing record — the backend decides that; only the shape is checked. */
export const idParam = () => z.optional(z.string().check(z.trim(), z.refine(isUuid)));

/** A calendar date `YYYY-MM-DD` that exists (`2026-02-30` does not). */
export const dateParam = () =>
  z.optional(z.string().check(z.trim(), z.refine(isCalendarDate, "not a calendar date")));

/**
 * The URL's `from`/`to` (dates) -> the instants the backend expects, in the organization's timezone:
 * `from` is the start of its day, `to` the end of its day (inclusive). Everything else is untouched.
 * Do this once, on the server, where the page parses its URL — loaders, queries and cache keys then
 * all carry the same instants.
 */
export function dateRangeToInstants<T extends { from?: string; to?: string }>(
  filters: T,
  timeZone: string | null,
): T {
  const { from, to, ...rest } = filters;
  return {
    ...rest,
    ...(from ? { from: startOfDayInstant(from, timeZone) } : {}),
    ...(to ? { to: endOfDayInstant(to, timeZone) } : {}),
  } as T;
}

/** A search text (`?q=`), trimmed, 1–100 characters — the backend's own bound. Anything else reads as "not set". */
export const searchParam = () => z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(100)));
