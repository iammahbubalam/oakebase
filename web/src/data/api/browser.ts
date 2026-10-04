import createClient from "openapi-fetch";
import type { paths } from "@/generated/schema";
import { isApiError } from "./errors";
import { dataOrThrow, type FetchResult } from "./result";

/**
 * The browser's typed API client. Every path, parameter and response type comes from the backend's own
 * OpenAPI spec (`pnpm gen:api`), so a renamed field fails the build instead of production.
 *
 * Calls go to our own Next.js server (`/api/backend/...`), which adds the access token from an
 * httpOnly cookie and forwards to Spring. Never call Spring directly from the browser.
 *
 * Usage: `const product = await unwrap(api.GET("/api/v1/products/{id}", { params: { path: { id } } }))`
 */
export const api = createClient<paths>({
  // Relative on purpose: on the server this has no origin and fails at once — server code uses
  // `serverApi` (data/api/server.ts) and never calls its own proxy route (rule C9).
  baseUrl: "/api/backend",
  credentials: "same-origin",
});

/**
 * Returns `data`, or throws an {@link ApiError} carrying the backend's error `code` and category.
 * A request that got no answer at all becomes a `network` ApiError.
 */
export async function unwrap<T>(promise: Promise<FetchResult<T>>): Promise<T> {
  try {
    return await dataOrThrow(promise);
  } catch (error) {
    if (isApiError(error) && error.status === 401 && typeof window !== "undefined") {
      // The session is gone (the proxy already tried to refresh). A full page load, not a client
      // navigation, so every cached query and in-memory state from the old session is dropped.
      // eslint-disable-next-line @next/next/no-location-assign-relative-destination -- a full load is the point: it drops every cached query of the ended session
      window.location.assign(`/login?next=${encodeURIComponent(window.location.pathname)}`);
    }
    throw error;
  }
}

/** The ETag of a response, for the `If-Match` header of the next edit (master data, rule 7). */
export function etagOf(response: Response): string | undefined {
  return response.headers.get("etag") ?? undefined;
}
