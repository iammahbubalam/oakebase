import { NextResponse, type NextRequest } from "next/server";

/**
 * Route guard. A page without a session (no refresh-token cookie) goes to /login; /login with a
 * session goes home. Whether the session is still valid is decided by the backend on the first
 * API call — this only avoids rendering an app shell for someone who never signed in.
 * API routes are excluded: they answer 401 themselves.
 */
export function proxy(request: NextRequest) {
  const signedIn = request.cookies.has("oke_rt");
  const { pathname, search } = request.nextUrl;
  const onLogin = pathname === "/login";

  if (!signedIn && !onLogin) {
    const url = new URL("/login", request.url);
    if (pathname !== "/") url.searchParams.set("next", pathname + search);
    return NextResponse.redirect(url);
  }
  if (signedIn && onLogin) {
    return NextResponse.redirect(new URL("/", request.url));
  }
  return NextResponse.next();
}

export const config = {
  matcher: ["/((?!api|_next/static|_next/image|favicon.ico|.*\\.(?:svg|png|jpg|ico|webp)$).*)"],
};
