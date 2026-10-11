import "server-only";
import { apiBaseUrl, BACKEND_TIMEOUT_MS } from "@/lib/config/server-env";
import { clientHeaders, type ClientContext } from "./client-address";
import type { Tokens } from "./cookies";

type TokenResponse = {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  accountId: string;
  displayName: string;
};

/**
 * `rejected`: the backend refused the refresh token (expired, revoked, reused) — the session is over.
 * `unavailable`: no usable answer (network, timeout, 5xx) — the session may be fine; keep the cookies.
 */
export type RefreshOutcome = { ok: true; tokens: Tokens } | { ok: false; reason: "rejected" | "unavailable" };

/**
 * One refresh per refresh token at a time. The backend rotates refresh tokens and treats a reused
 * one as theft — it revokes the whole session. Two requests that hit an expired access token at
 * the same moment must therefore share one refresh, not each send the same token.
 *
 * In-process only: correct for the single Next.js server we run (ADR-026). A retry from another
 * process within 30 s is accepted by the backend's refresh grace window (core plan 19f.2).
 */
const inFlight = new Map<string, Promise<RefreshOutcome>>();

export function refreshOnce(
  refreshToken: string,
  deviceId: string,
  client?: ClientContext,
): Promise<RefreshOutcome> {
  const existing = inFlight.get(refreshToken);
  if (existing) return existing;
  const attempt = doRefresh(refreshToken, deviceId, client).then((outcome) => {
    // Keep a settled answer briefly, so a request that still carries the old token (sent before the
    // browser received the new cookies) reuses it instead of presenting a rotated token again.
    // A backend that did not answer is not an answer: the next request may try again at once.
    if (!outcome.ok && outcome.reason === "unavailable") inFlight.delete(refreshToken);
    else setTimeout(() => inFlight.delete(refreshToken), 10_000);
    return outcome;
  });
  inFlight.set(refreshToken, attempt);
  return attempt;
}

async function doRefresh(
  refreshToken: string,
  deviceId: string,
  client?: ClientContext,
): Promise<RefreshOutcome> {
  let res: Response;
  try {
    res = await fetch(`${apiBaseUrl()}/api/v1/auth/refresh`, {
      method: "POST",
      headers: { ...clientHeaders(client), "Content-Type": "application/json", "X-Device-Id": deviceId },
      body: JSON.stringify({ refreshToken }),
      cache: "no-store",
      signal: AbortSignal.timeout(BACKEND_TIMEOUT_MS),
    });
  } catch {
    return { ok: false, reason: "unavailable" };
  }
  // Not an answer about the session: an outage, or the backend's per-IP auth rate limit (429, shared by a whole office)
  // or a timeout (408). Ending the session for those would sign everyone out mid-entry; the next request retries.
  if (res.status >= 500 || res.status === 429 || res.status === 408)
    return { ok: false, reason: "unavailable" };
  if (!res.ok) return { ok: false, reason: "rejected" };
  const body = (await res.json()) as TokenResponse;
  return { ok: true, tokens: { accessToken: body.accessToken, refreshToken: body.refreshToken } };
}

export async function login(
  username: string,
  password: string,
  deviceId: string,
  client: ClientContext,
): Promise<
  | { ok: true; tokens: Tokens; displayName: string }
  | { ok: false; status: number; body: unknown; retryAfter?: string }
> {
  let res: Response;
  try {
    res = await fetch(`${apiBaseUrl()}/api/v1/auth/login`, {
      method: "POST",
      headers: { ...clientHeaders(client), "Content-Type": "application/json", "X-Device-Id": deviceId },
      body: JSON.stringify({ username, password }),
      cache: "no-store",
      signal: AbortSignal.timeout(BACKEND_TIMEOUT_MS),
    });
  } catch (cause) {
    // Spring did not answer: the same 502/504 the proxy route gives (ADR-028), not a crash.
    const timedOut = cause instanceof DOMException && cause.name === "TimeoutError";
    return {
      ok: false,
      status: timedOut ? 504 : 502,
      body: {
        code: timedOut ? "WEB.TIMEOUT" : "WEB.UNREACHABLE",
        message: "Can't reach the server right now. Try again in a moment.",
      },
    };
  }
  if (!res.ok) {
    return {
      ok: false,
      status: res.status,
      body: await res.json().catch(() => null),
      // A rate-limited sign-in says how long to wait; the form counts it down (W-024).
      retryAfter: res.headers.get("retry-after") ?? undefined,
    };
  }
  const body = (await res.json()) as TokenResponse;
  return {
    ok: true,
    tokens: { accessToken: body.accessToken, refreshToken: body.refreshToken },
    displayName: body.displayName,
  };
}

export async function logout(refreshToken: string, client?: ClientContext): Promise<void> {
  await fetch(`${apiBaseUrl()}/api/v1/auth/logout`, {
    method: "POST",
    headers: { ...clientHeaders(client), "Content-Type": "application/json" },
    body: JSON.stringify({ refreshToken }),
    cache: "no-store",
    signal: AbortSignal.timeout(BACKEND_TIMEOUT_MS),
  }).catch(() => undefined);
}
