import * as z from "zod/mini";
import { endOfDayInstant, isCalendarDate, startOfDayInstant } from "@/domain/datetime";

/**
 * Building blocks for a page's URL parameters (rule D4). Each is optional and **strict**: anything
 * that is not what the backend accepts reads as "not set", so a mistyped link shows the unfiltered
 * page instead of the backend's 400. Use with `parseSearchParams`.
 */

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** An entity id (UUID). Not an existing record — the backend decides that; only the shape is checked. */
export const idParam = () => z.optional(z.string().check(z.trim(), z.regex(UUID)));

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
