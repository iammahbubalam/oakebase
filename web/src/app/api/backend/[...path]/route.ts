import { NextResponse, type NextRequest } from "next/server";
import { apiBaseUrl, BACKEND_TIMEOUT_MS } from "@/lib/config/server-env";
import { ACCESS_COOKIE, clearSessionCookies } from "@/lib/session/cookies";
import { clientContext, clientHeaders } from "@/lib/session/client-address";
import { isSameOrigin } from "@/lib/session/origin";
import {
  FORWARDED_REQUEST_HEADERS,
  FORWARDED_RESPONSE_HEADERS,
  correlationIdFor,
  isWrite,
  pickHeaders,
  proxiedPath,
} from "@/lib/session/proxy-rules";

/**
 * The browser's only way to Spring: `/api/backend/api/v1/...` → `${API}/api/v1/...` (rules in
 * `lib/session/proxy-rules.ts`, W-008).
 *
 * - `proxy.ts` has already refreshed the session (ADR-009); this adds the access token from the
 *   httpOnly cookie and never refreshes itself. A 401 from Spring means the session is over: the
 *   cookies are cleared and the browser goes to /login.
 * - Only `/api/v1/…`, never `/api/v1/auth/…`. Cross-origin writes are refused.
 * - Forwards the client's `Idempotency-Key` and `If-Match` as they are — never invents a key, so a
 *   missing one surfaces as Spring's 428 (our bug) instead of hiding it (rule E1).
 * - `X-Correlation-Id` both ways; a timeout; the upstream call is cancelled if the browser leaves.
 */
async function handle(request: NextRequest, ctx: RouteContext<"/api/backend/[...path]">) {
  if (isWrite(request.method) && !isSameOrigin(request)) {
    return NextResponse.json(
      { code: "WEB.CROSS_ORIGIN", message: "Cross-origin request refused" },
      { status: 403 },
    );
  }
  const path = proxiedPath((await ctx.params).path);
  if (!path) {
    return NextResponse.json({ code: "COMMON.ENDPOINT_NOT_FOUND", message: "Unknown path" }, { status: 404 });
  }

  const correlationId = correlationIdFor(request.headers.get("x-correlation-id"));
  const headers = pickHeaders(request.headers, FORWARDED_REQUEST_HEADERS);
  headers.set("x-correlation-id", correlationId);
  for (const [name, value] of Object.entries(clientHeaders(clientContext(request.headers))))
    headers.set(name, value);
  const accessToken = request.cookies.get(ACCESS_COOKIE)?.value;
  if (accessToken) headers.set("authorization", `Bearer ${accessToken}`);

  let upstream: Response;
  try {
    upstream = await fetch(`${apiBaseUrl()}${path}${request.nextUrl.search}`, {
      method: request.method,
      headers,
      body: isWrite(request.method) ? await request.arrayBuffer() : undefined,
      cache: "no-store",
      redirect: "manual",
      // Give up after the timeout, and stop Spring's work as soon as the browser goes away.
      signal: AbortSignal.any([request.signal, AbortSignal.timeout(BACKEND_TIMEOUT_MS)]),
    });
  } catch (cause) {
    if (request.signal.aborted) return new NextResponse(null, { status: 499 }); // nobody is listening
    const timedOut = cause instanceof DOMException && cause.name === "TimeoutError";
    console.error(
      `[proxy] ${request.method} ${path} → ${timedOut ? "timeout" : "no answer"} (correlationId ${correlationId})`,
    );
    return NextResponse.json(
      {
        code: timedOut ? "WEB.TIMEOUT" : "WEB.UNREACHABLE",
        message: timedOut ? "The server did not answer in time." : "The server could not be reached.",
        correlationId,
      },
      { status: timedOut ? 504 : 502, headers: { "x-correlation-id": correlationId } },
    );
  }

  const response = new NextResponse(upstream.status === 204 ? null : upstream.body, {
    status: upstream.status,
    headers: pickHeaders(upstream.headers, FORWARDED_RESPONSE_HEADERS),
  });
  if (upstream.status === 401) clearSessionCookies(response);
  return response;
}

export const GET = handle;
export const POST = handle;
export const PUT = handle;
export const PATCH = handle;
export const DELETE = handle;
