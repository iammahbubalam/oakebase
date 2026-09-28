import "server-only";
import { refreshOnce } from "./backend-auth";
import type { ClientContext } from "./client-address";
import type { Tokens } from "./cookies";
import { needsRefresh } from "./jwt-exp";

/**
 * What `proxy.ts` must do with the session before a page renders or a proxied call runs:
 * - `none`: nobody is signed in (no refresh token)
 * - `fresh`: the access token is good for at least another minute — nothing to do
 * - `rotated`: refreshed; hand the new tokens to this request and to the browser
 * - `lost`: the backend ended the session — sign out
 * - `unavailable`: the backend did not answer — change nothing, the request will fail on its own
 */
export type SessionState =
  | { kind: "none" }
  | { kind: "fresh" }
  | { kind: "rotated"; tokens: Tokens }
  | { kind: "lost" }
  | { kind: "unavailable" };

export type SessionCookies = { accessToken?: string; refreshToken?: string; deviceId?: string };

/**
 * The one place a session is refreshed (ADR-009). Server Components cannot set cookies, and the
 * backend revokes the whole session family when a rotated refresh token is reused, so refreshing
 * anywhere else would race this.
 */
export async function ensureFreshSession(
  cookies: SessionCookies,
  now: number = Date.now(),
  refresh: typeof refreshOnce = refreshOnce,
  client?: ClientContext,
): Promise<SessionState> {
  if (!cookies.refreshToken) return { kind: "none" };
  if (!needsRefresh(cookies.accessToken, now)) return { kind: "fresh" };
  const outcome = await refresh(cookies.refreshToken, cookies.deviceId ?? "", client);
  if (outcome.ok) return { kind: "rotated", tokens: outcome.tokens };
  return { kind: outcome.reason === "rejected" ? "lost" : "unavailable" };
}
