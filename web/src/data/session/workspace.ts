import "server-only";
import { cache } from "react";
import { requireSession } from "./get-session";
import { resolveOrganization, visibleOrganizations } from "./resolve-organization";
import { withStructure } from "./structure";

/**
 * Who is signed in and which organization the URL names — what every signed-in layout and page
 * starts from. Once per request: the layout and the page render in parallel and share it.
 * Call it through `attempt()`, so an unreachable backend becomes an error state, not a crash.
 */
export const loadWorkspace = cache(async (orgSegment: string) => {
  const base = await requireSession();
  const [organization, organizations] = await Promise.all([
    resolveOrganization(orgSegment),
    visibleOrganizations(),
  ]);
  // The tree only for people whose grants need it, read once per request (data/session/structure.ts).
  const session = await withStructure(base, organization.id);
  return { session, organization, organizations };
});
