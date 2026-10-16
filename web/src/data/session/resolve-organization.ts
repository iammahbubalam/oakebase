import "server-only";
import { notFound } from "next/navigation";
import { cache } from "react";
import { serverApi, unwrap } from "@/data/api/server";
import type { Session } from "@/domain/access";
import type { components } from "@/generated/schema";
import { orgSlug } from "@/lib/url/org-path";
import { requireSession } from "./get-session";

type OrganizationView = components["schemas"]["OrganizationView"];

/** The organization a signed-in page works in, resolved from the URL (ADR-012). */
export type OrganizationContext = {
  id: string;
  code: string;
  /** The URL segment: the code in lower case. */
  slug: string;
  name: string;
  /**
   * For the formatters (W-020). `/me` carries them for everyone (F-002), so a user who holds roles at one place only has them
   * too. Typed as nullable because the formatters accept "unknown" (they then show UTC and say so).
   */
  timezone: string | null;
  baseCurrency: string | null;
};

/**
 * Every organization this user may work in: those `GET /organizations` returns (the backend
 * filters to `ORGANIZATION.READ` at organization scope), plus their own organization from `/me` —
 * staff who hold roles at one place usually cannot read it, but it is still where they work.
 * Once per request.
 */
export const visibleOrganizations = cache(async (): Promise<OrganizationContext[]> => {
  const session = await requireSession();
  const listed = await unwrap(serverApi.GET("/api/v1/organizations"));
  return mergeVisible(listed, session);
});

/** The organization named in the URL, or the 404 page. The segment is untrusted input. */
export async function resolveOrganization(segment: string): Promise<OrganizationContext> {
  const organization = pickOrganization(await visibleOrganizations(), segment);
  if (!organization) notFound();
  return organization;
}

/** Where `/` goes: the user's own organization, else the first one they may see; null if none. */
export async function homeOrganization(): Promise<OrganizationContext | null> {
  const [session, visible] = await Promise.all([requireSession(), visibleOrganizations()]);
  return visible.find((o) => o.id === session.organization?.id) ?? visible[0] ?? null;
}

export function mergeVisible(listed: OrganizationView[], session: Session): OrganizationContext[] {
  const all = listed.map(fromView);
  const own = session.organization;
  if (own && !all.some((o) => o.id === own.id)) {
    all.push({ ...own, slug: orgSlug(own.code) });
  }
  return all.sort((a, b) => a.code.localeCompare(b.code));
}

export function pickOrganization(
  visible: OrganizationContext[],
  segment: string,
): OrganizationContext | undefined {
  return visible.find((o) => o.slug === segment.toLowerCase());
}

function fromView(o: OrganizationView): OrganizationContext {
  return {
    id: o.id,
    code: o.code,
    slug: orgSlug(o.code),
    name: o.name,
    timezone: o.timezone,
    baseCurrency: o.baseCurrency,
  };
}
