import "server-only";
import { apiBaseUrl } from "@/lib/config/server-env";
import type { Tokens } from "./cookies";

type TokenResponse = {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  accountId: string;
  displayName: string;
};

export type RefreshOutcome = { ok: true; tokens: Tokens } | { ok: false };

/**
 * One refresh per refresh token at a time. The backend rotates refresh tokens and treats a reused
 * one as theft — it revokes the whole session. Two requests that hit an expired access token at
 * the same moment must therefore share one refresh, not each send the same token.
 *
 * In-process only: correct for a single Next.js server. Running several instances needs a shared
 * lock or the backend's refresh grace window (docs/core/BACKLOG.md → identity).
 */
const inFlight = new Map<string, Promise<RefreshOutcome>>();

export function refreshOnce(refreshToken: string, deviceId: string): Promise<RefreshOutcome> {
  const existing = inFlight.get(refreshToken);
  if (existing) return existing;
  const attempt = doRefresh(refreshToken, deviceId).finally(() => {
    // Keep the settled result briefly so a request that arrives just after still reuses it.
    setTimeout(() => inFlight.delete(refreshToken), 10_000);
  });
  inFlight.set(refreshToken, attempt);
  return attempt;
}

async function doRefresh(refreshToken: string, deviceId: string): Promise<RefreshOutcome> {
  const res = await fetch(`${apiBaseUrl()}/api/v1/auth/refresh`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-Device-Id": deviceId },
    body: JSON.stringify({ refreshToken }),
    cache: "no-store",
  });
  if (!res.ok) return { ok: false };
  const body = (await res.json()) as TokenResponse;
  return { ok: true, tokens: { accessToken: body.accessToken, refreshToken: body.refreshToken } };
}

export async function login(
  username: string,
  password: string,
  deviceId: string,
  userAgent: string | null,
): Promise<{ ok: true; tokens: Tokens; displayName: string } | { ok: false; status: number; body: unknown }> {
  const res = await fetch(`${apiBaseUrl()}/api/v1/auth/login`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Device-Id": deviceId,
      ...(userAgent ? { "User-Agent": userAgent } : {}),
    },
    body: JSON.stringify({ username, password }),
    cache: "no-store",
  });
  if (!res.ok) {
    return { ok: false, status: res.status, body: await res.json().catch(() => null) };
  }
  const body = (await res.json()) as TokenResponse;
  return {
    ok: true,
    tokens: { accessToken: body.accessToken, refreshToken: body.refreshToken },
    displayName: body.displayName,
  };
}

export async function logout(refreshToken: string): Promise<void> {
  await fetch(`${apiBaseUrl()}/api/v1/auth/logout`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ refreshToken }),
    cache: "no-store",
  }).catch(() => undefined);
}
