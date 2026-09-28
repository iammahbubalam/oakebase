import "server-only";
import { cookies } from "next/headers";
import { ACCESS_COOKIE } from "./cookies";

/**
 * The access token of the current request, for server-side calls to Spring. `proxy.ts` has already
 * refreshed it if it was about to expire (ADR-009), so the value read here is the current one.
 */
export async function readAccessToken(): Promise<string | undefined> {
  return (await cookies()).get(ACCESS_COOKIE)?.value;
}
