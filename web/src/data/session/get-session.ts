import "server-only";
import { redirect } from "next/navigation";
import { cache } from "react";
import { isApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import type { Session } from "@/domain/access";
import type { components } from "@/generated/schema";

type MeView = components["schemas"]["MeView"];

/**
 * The signed-in user, from `GET /api/v1/me`, once per request however many components ask
 * (`React.cache`). `null` when the backend says the session is gone. Server-only: client leaves get
 * booleans or a small snapshot from their page, never this object (auth-and-permissions.md).
 */
export const getSession = cache(async (): Promise<Session | null> => {
  try {
    return toSession(await unwrap(serverApi.GET("/api/v1/me")));
  } catch (error) {
    if (isApiError(error) && error.category === "unauthenticated") return null;
    throw error;
  }
});

/** The signed-in user, or a redirect to /login — the first await of every signed-in page. */
export async function requireSession(): Promise<Session> {
  const session = await getSession();
  if (!session) redirect("/login");
  return session;
}

export function toSession(me: MeView): Session {
  return {
    userId: me.id,
    displayName: me.displayName,
    superAdmin: me.superAdmin,
    organization: me.organization
      ? {
          id: me.organization.id,
          code: me.organization.code,
          name: me.organization.name,
          timezone: me.organization.timezone,
          baseCurrency: me.organization.baseCurrency,
        }
      : null,
    grants: me.grants.map((g) => ({ permission: g.permission, scopeType: g.scopeType, scopeId: g.scopeId })),
    // Attached by `loadWorkspace` once the organization is known (data/session/structure.ts).
    structure: null,
  };
}
