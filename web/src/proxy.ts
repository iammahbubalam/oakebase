import { NextResponse, type NextRequest } from "next/server";
import {
  ACCESS_COOKIE,
  DEVICE_COOKIE,
  REFRESH_COOKIE,
  clearSessionCookies,
  setSessionCookies,
  type Tokens,
} from "@/lib/session/cookies";
import { cspReportOnly, isDevelopment } from "@/lib/config/server-env";
import { CSP_HEADER, CSP_REPORT_ONLY_HEADER, buildCsp, newNonce } from "@/lib/security/csp";
import { clientContext } from "@/lib/session/client-address";
import { ensureFreshSession } from "@/lib/session/refresh";

/**
 * Runs before every page and every `/api/backend` call.
 *
 * 1. Route guard: no session → pages go to /login (API calls get 401); /login with a session goes home.
 * 2. **The one place a session is refreshed** (ADR-009): an access token that is missing or has
 *    less than a minute left is refreshed here, once, before anything renders. The new tokens reach
 *    this request through its `cookie` header (so Server Components and the proxy route read them)
 *    and the browser through `Set-Cookie`.
 * 3. A session the backend has ended is signed out: cookies cleared, back to /login.
 */
export async function proxy(request: NextRequest) {
  const forwardedProto = firstForwardedProto(request);
  if (forwardedProto === "http") {
    const redirect = new URL(request.url);
    redirect.protocol = "https:";
    return NextResponse.redirect(redirect);
  }
  const nonce = newNonce();
  const mode = cspReportOnly ? CSP_REPORT_ONLY_HEADER : CSP_HEADER;
  const policy = buildCsp({ nonce, development: isDevelopment });
  const response = await guard(request, { nonce, header: mode, policy });
  response.headers.set(mode, policy);
  if (forwardedProto === "https") {
    response.headers.set("strict-transport-security", "max-age=31536000; includeSubDomains");
  }
  return response;
}

type Csp = { nonce: string; header: string; policy: string };

function firstForwardedProto(request: NextRequest): string | undefined {
  return request.headers.get("x-forwarded-proto")?.split(",")[0]?.trim().toLowerCase();
}

/** The request headers the page renders with: Next reads the nonce from the policy header and puts it on its scripts. */
function withCsp(headers: Headers, csp: Csp): Headers {
  headers.set("x-nonce", csp.nonce);
  headers.set(csp.header, csp.policy);
  return headers;
}

async function guard(request: NextRequest, csp: Csp) {
  const { pathname, search } = request.nextUrl;
  const isApi = pathname.startsWith("/api/");
  const onLogin = pathname === "/login";
  const hasSession = request.cookies.has(REFRESH_COOKIE);

  if (onLogin) {
    return hasSession
      ? NextResponse.redirect(new URL("/", request.url))
      : NextResponse.next({ request: { headers: withCsp(new Headers(request.headers), csp) } });
  }
  if (!hasSession) return signedOut(request, isApi, pathname + search);

  const state = await ensureFreshSession(
    {
      accessToken: request.cookies.get(ACCESS_COOKIE)?.value,
      refreshToken: request.cookies.get(REFRESH_COOKIE)?.value,
      deviceId: request.cookies.get(DEVICE_COOKIE)?.value,
    },
    Date.now(),
    undefined,
    clientContext(request.headers),
  );

  switch (state.kind) {
    case "rotated":
      return withTokens(request, state.tokens, csp);
    case "lost":
    case "none": {
      const response = signedOut(request, isApi, pathname + search);
      clearSessionCookies(response);
      return response;
    }
    case "fresh":
    case "unavailable":
      // Unavailable: the backend did not answer the refresh; the request itself will fail with a
      // network error and the user can retry. Signing them out for an outage would lose their work.
      return NextResponse.next({ request: { headers: withCsp(new Headers(request.headers), csp) } });
  }
}

function signedOut(request: NextRequest, isApi: boolean, path: string): NextResponse {
  if (isApi) {
    return NextResponse.json({ code: "COMMON.UNAUTHENTICATED", message: "Not signed in" }, { status: 401 });
  }
  const url = new URL("/login", request.url);
  if (path !== "/") url.searchParams.set("next", path);
  return NextResponse.redirect(url);
}

/** Continues the request with the new tokens in its cookie header, and sets them in the browser. */
function withTokens(request: NextRequest, tokens: Tokens, csp: Csp): NextResponse {
  request.cookies.set(ACCESS_COOKIE, tokens.accessToken);
  request.cookies.set(REFRESH_COOKIE, tokens.refreshToken);
  const headers = withCsp(new Headers(request.headers), csp);
  headers.set("cookie", request.cookies.toString());
  const response = NextResponse.next({ request: { headers } });
  setSessionCookies(response, tokens);
  return response;
}

export const config = {
  matcher: [
    "/api/backend/:path*",
    // Every page, but not our auth routes, Next's own files or static assets.
    "/((?!api|_next/static|_next/image|favicon.ico|.*\\.(?:svg|png|jpg|ico|webp)$).*)",
  ],
};
