import "server-only";
import { cookies, headers } from "next/headers";
import { clientContext, type ClientContext } from "./client-address";
import { ACCESS_COOKIE } from "./cookies";

/**
 * The access token of the current request, for server-side calls to Spring. `proxy.ts` has already
 * refreshed it if it was about to expire (ADR-009), so the value read here is the current one.
 */
export async function readAccessToken(): Promise<string | undefined> {
  return (await cookies()).get(ACCESS_COOKIE)?.value;
}

/** The caller's address and browser, for server-side calls made on their behalf (ADR-033). */
export async function readClientContext(): Promise<ClientContext> {
  return clientContext(await headers());
}
