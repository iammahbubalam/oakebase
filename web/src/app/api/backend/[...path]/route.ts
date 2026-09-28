import { NextResponse, type NextRequest } from "next/server";
import { apiBaseUrl } from "@/lib/config/server-env";
import { isSameOrigin } from "@/lib/session/origin";
import {
  ACCESS_COOKIE,
  DEVICE_COOKIE,
  REFRESH_COOKIE,
  clearSessionCookies,
  setSessionCookies,
  type Tokens,
} from "@/lib/session/cookies";
import { refreshOnce } from "@/lib/session/backend-auth";

/**
 * The only way the browser reaches the Spring API. `/api/backend/api/v1/...` → `${API}/api/v1/...`.
 *
 * - Adds `Authorization: Bearer <access token>` from the httpOnly cookie.
 * - No access token (expired cookie) or a 401 → refreshes once (shared across concurrent requests)
 *   and retries; if refresh fails, the session cookies are cleared and the 401 passes through.
 * - Adds an `Idempotency-Key` to every POST that lacks one (rule 13). A client that may retry the
 *   same logical command should send its own key so the retry replays instead of duplicating.
 * - Refuses cross-origin writes.
 */
const FORWARDED_REQUEST_HEADERS = ["content-type", "accept", "if-match", "idempotency-key"];
const FORWARDED_RESPONSE_HEADERS = ["content-type", "etag", "location", "retry-after"];

async function handle(request: NextRequest, ctx: RouteContext<"/api/backend/[...path]">) {
  if (request.method !== "GET" && request.method !== "HEAD" && !isSameOrigin(request)) {
    return NextResponse.json(
      { code: "WEB.CROSS_ORIGIN", message: "Cross-origin request refused" },
      { status: 403 },
    );
  }
  const { path } = await ctx.params;
  if (path[0] !== "api") {
    return NextResponse.json({ code: "COMMON.ENDPOINT_NOT_FOUND", message: "Unknown path" }, { status: 404 });
  }
  const target = `${apiBaseUrl()}/${path.map(encodeURIComponent).join("/")}${request.nextUrl.search}`;

  const headers = new Headers();
  for (const name of FORWARDED_REQUEST_HEADERS) {
    const value = request.headers.get(name);
    if (value) headers.set(name, value);
  }
  if (request.method === "POST" && !headers.has("idempotency-key")) {
    headers.set("idempotency-key", crypto.randomUUID());
  }
  const body =
    request.method === "GET" || request.method === "HEAD" ? undefined : await request.arrayBuffer();

  const refreshToken = request.cookies.get(REFRESH_COOKIE)?.value;
  const deviceId = request.cookies.get(DEVICE_COOKIE)?.value ?? "";
  let accessToken = request.cookies.get(ACCESS_COOKIE)?.value;
  let rotated: Tokens | null = null;
  let sessionLost = false;

  const tryRefresh = async () => {
    if (!refreshToken) return false;
    const outcome = await refreshOnce(refreshToken, deviceId);
    if (!outcome.ok) {
      sessionLost = true;
      return false;
    }
    rotated = outcome.tokens;
    accessToken = outcome.tokens.accessToken;
    return true;
  };

  if (!accessToken) await tryRefresh();

  const send = () =>
    fetch(target, {
      method: request.method,
      headers: accessToken ? new Headers([...headers, ["authorization", `Bearer ${accessToken}`]]) : headers,
      body,
      cache: "no-store",
      redirect: "manual",
    });

  let upstream = await send();
  if (upstream.status === 401 && !rotated && (await tryRefresh())) {
    upstream = await send();
  }

  const responseHeaders = new Headers();
  for (const name of FORWARDED_RESPONSE_HEADERS) {
    const value = upstream.headers.get(name);
    if (value) responseHeaders.set(name, value);
  }
  const response = new NextResponse(upstream.status === 204 ? null : upstream.body, {
    status: upstream.status,
    headers: responseHeaders,
  });
  if (rotated) setSessionCookies(response, rotated);
  if (sessionLost || upstream.status === 401) clearSessionCookies(response);
  return response;
}

export const GET = handle;
export const POST = handle;
export const PUT = handle;
export const PATCH = handle;
export const DELETE = handle;
