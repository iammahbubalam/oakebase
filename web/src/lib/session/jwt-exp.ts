import "server-only";

/**
 * When a JWT expires, in epoch milliseconds — read from its payload **without** verifying the
 * signature. That is deliberate and safe here: the value only decides whether to refresh early.
 * Spring verifies every token it receives; a forged `exp` gains nothing but a refresh.
 */
export function expiresAt(token: string | undefined): number | undefined {
  const payload = token?.split(".")[1];
  if (!payload) return undefined;
  try {
    const json = JSON.parse(atob(payload.replace(/-/g, "+").replace(/_/g, "/"))) as { exp?: unknown };
    return typeof json.exp === "number" ? json.exp * 1000 : undefined;
  } catch {
    return undefined;
  }
}

/** Refresh this long before expiry, so a request never reaches Spring with a token about to lapse. */
export const REFRESH_LEEWAY_MS = 60_000;

/** A missing, unreadable or nearly expired access token needs a refresh. */
export function needsRefresh(accessToken: string | undefined, now: number = Date.now()): boolean {
  const exp = expiresAt(accessToken);
  return exp === undefined || exp - now < REFRESH_LEEWAY_MS;
}
