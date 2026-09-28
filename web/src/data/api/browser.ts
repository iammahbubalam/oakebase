import createClient from "openapi-fetch";
import type { paths } from "@/generated/schema";
import { ApiError, type ErrorBody } from "./errors";

/**
 * The one typed API client. Every path, parameter and response type comes from the backend's own
 * OpenAPI spec (`pnpm gen:api`), so a renamed field fails the build instead of production.
 *
 * Calls go to our own Next.js server (`/api/backend/...`), which adds the access token from an
 * httpOnly cookie and forwards to Spring. Never call Spring directly from the browser.
 *
 * Usage: `const product = await unwrap(api.GET("/api/v1/products/{id}", { params: { path: { id } } }))`
 */
export const api = createClient<paths>({
  baseUrl: typeof window === "undefined" ? "http://localhost/api/backend" : "/api/backend",
  credentials: "same-origin",
});

type FetchResult<T> = { data?: T; error?: unknown; response: Response };

/** Returns `data`, or throws an {@link ApiError} carrying the backend's error `code`. */
export async function unwrap<T>(promise: Promise<FetchResult<T>>): Promise<T> {
  const { data, error, response } = await promise;
  if (!response.ok) {
    if (response.status === 401 && typeof window !== "undefined") {
      // The session is gone (the proxy already tried to refresh). A full page load, not a client
      // navigation, so every cached query and in-memory state from the old session is dropped.
      // eslint-disable-next-line @next/next/no-location-assign-relative-destination
      window.location.assign(`/login?next=${encodeURIComponent(window.location.pathname)}`);
    }
    throw new ApiError(response.status, (error as Partial<ErrorBody>) ?? null);
  }
  return data as T;
}

/** The ETag of a response, for the `If-Match` header of the next edit (master data, rule 7). */
export function etagOf(response: Response): string | undefined {
  return response.headers.get("etag") ?? undefined;
}
