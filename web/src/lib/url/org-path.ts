import type { Route } from "next";

/**
 * Signed-in URLs start with the organization's code in lower case (ADR-012): `/demo/sales`.
 * Menu entries and links inside an area are written relative to it (`/sales`); this joins them.
 */
export function orgPath(orgSlug: string, path: string = "/"): Route {
  const rest = path === "/" ? "" : path;
  // `/[org]/…` is a dynamic route: the compiler cannot know which codes exist, only this shape.
  return `/${encodeURIComponent(orgSlug)}${rest}` as Route;
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * The same page in another organization: `/demo/sales/orders?q=1` → `/main/sales/orders?q=1`.
 * A record belongs to one organization, so a record page (`…/products/<id>`) switches to its list
 * (`/main/catalog/products`) rather than to a guaranteed 404; its query string is dropped too.
 */
export function switchOrganizationPath(pathname: string, search: string, toSlug: string): Route {
  const segments = pathname.split("/").slice(2).filter(Boolean);
  const recordAt = segments.findIndex((s) => UUID.test(s));
  const kept = recordAt === -1 ? segments : segments.slice(0, recordAt);
  const target = orgPath(toSlug, kept.length ? `/${kept.join("/")}` : "/");
  return (recordAt === -1 ? `${target}${search}` : target) as Route;
}

/** The URL segment for an organization code. Codes are immutable, so this never changes. */
export const orgSlug = (code: string) => code.toLowerCase();
