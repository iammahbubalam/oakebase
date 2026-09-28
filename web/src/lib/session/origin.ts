import "server-only";
import type { NextRequest } from "next/server";

/**
 * Cookies authenticate every call to our own server, so a state-changing request must come from
 * our own pages. SameSite=Lax already blocks most cross-site POSTs; this is the second lock.
 * Browsers always send `Origin` on POST/PUT/PATCH/DELETE.
 */
export function isSameOrigin(request: NextRequest): boolean {
  const origin = request.headers.get("origin");
  if (!origin) return false;
  const host = request.headers.get("x-forwarded-host") ?? request.headers.get("host");
  try {
    return new URL(origin).host === host;
  } catch {
    return false;
  }
}
