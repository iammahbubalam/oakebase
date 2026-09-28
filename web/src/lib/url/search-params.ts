import type * as z from "zod/mini";

/** What Next 16 hands a page (after `await props.searchParams`). */
export type RawSearchParams = Record<string, string | string[] | undefined>;

/** One schema per URL parameter the page understands, e.g. `{ stage: z.optional(z.enum([...])) }`. */
export type SearchParamFields = Record<string, z.ZodMiniType>;

export type ParsedSearchParams<F extends SearchParamFields> = { [K in keyof F]: z.infer<F[K]> };

/**
 * Filters, tab and date range live in the URL (rule D4) and are untrusted input. This parses them
 * one field at a time: unknown parameters are dropped, a repeated one uses its first value, and a
 * missing **or malformed** value falls back to the field's default (the schema's value for
 * `undefined`) — a mistyped filter shows the unfiltered page, never an error page. Parse on the
 * server (page); the result feeds both the loader and the query key.
 */
export function parseSearchParams<F extends SearchParamFields>(
  fields: F,
  raw: RawSearchParams,
): ParsedSearchParams<F> {
  const out: Record<string, unknown> = {};
  for (const [name, schema] of Object.entries(fields)) {
    const value = raw[name];
    const parsed = schema.safeParse(Array.isArray(value) ? value[0] : value);
    out[name] = parsed.success ? parsed.data : fallback(schema);
  }
  return out as ParsedSearchParams<F>;
}

function fallback(schema: z.ZodMiniType): unknown {
  const parsed = schema.safeParse(undefined);
  return parsed.success ? parsed.data : undefined;
}

/**
 * The query string for a set of values: empty values are left out, keys are sorted so the same
 * filters always make the same URL (and the same cache key).
 */
export function toSearchString(values: Record<string, string | number | boolean | null | undefined>): string {
  const params = new URLSearchParams();
  for (const name of Object.keys(values).sort()) {
    const value = values[name];
    if (value !== undefined && value !== null && value !== "") params.set(name, String(value));
  }
  const search = params.toString();
  return search ? `?${search}` : "";
}
