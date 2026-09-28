import type { Route } from "next";

/**
 * Where to go after sign-in. Only a same-site path is allowed — `?next=https://evil.example`
 * or `//evil.example` would otherwise turn the login page into an open redirect.
 */
export function safeNext(next: string | null | undefined): Route {
  if (!next || !next.startsWith("/") || next.startsWith("//") || next.startsWith("/\\")) {
    return "/";
  }
  // A same-site path from the URL: it may name a page that does not exist (that page 404s), so the
  // compiler cannot prove it is a Route — this check is what makes it safe to navigate to.
  return next as Route;
}
