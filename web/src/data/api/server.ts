import "server-only";
import createClient from "openapi-fetch";
import type { paths } from "@/generated/schema";
import { apiBaseUrl, BACKEND_TIMEOUT_MS } from "@/lib/config/server-env";
import { readAccessToken, readClientContext } from "@/lib/session/access-token";
import { clientHeaders } from "@/lib/session/client-address";
import { ApiError, isFetchFailure } from "./errors";
import { dataOrThrow, type FetchResult } from "./result";

/**
 * The server's typed client for Spring (rule C9): Server Components and loaders call Spring
 * directly, never our own `/api/backend` route. Every call carries the session's access token
 * from the httpOnly cookie, a fresh `X-Correlation-Id`, `cache: "no-store"` (every Oakebase read is
 * per user and must be fresh — rule D12) and a timeout.
 *
 * Usage: `const me = await unwrap(serverApi.GET("/api/v1/me"))`
 */
export const serverApi = createClient<paths>({
  // A placeholder origin: the real one is read per request in serverFetch, so importing this
  // module never needs the environment (e.g. during `next build`).
  baseUrl: "http://spring",
  fetch: serverFetch,
});

/** `data`, or an {@link ApiError} with the backend's code and category. */
export function unwrap<T>(promise: Promise<FetchResult<T>>): Promise<T> {
  return dataOrThrow(promise);
}

async function serverFetch(request: Request): Promise<Response> {
  const url = new URL(request.url);
  const correlationId = crypto.randomUUID();
  const headers = new Headers(request.headers);
  headers.set("X-Correlation-Id", correlationId);
  const [token, client] = await Promise.all([readAccessToken(), readClientContext()]);
  for (const [name, value] of Object.entries(clientHeaders(client))) headers.set(name, value);
  if (token) headers.set("Authorization", `Bearer ${token}`);

  const target = `${apiBaseUrl()}${url.pathname}${url.search}`;
  let response: Response;
  try {
    response = await fetch(target, {
      method: request.method,
      headers,
      body: request.body,
      // Required by Node when streaming a request body.
      ...(request.body ? { duplex: "half" } : {}),
      cache: "no-store",
      signal: AbortSignal.timeout(BACKEND_TIMEOUT_MS),
    } as RequestInit);
  } catch (cause) {
    if (!isFetchFailure(cause)) throw cause; // e.g. Next.js deciding the route is dynamic
    logFailure(request.method, url.pathname, "no answer", correlationId);
    throw ApiError.network(cause, correlationId);
  }
  if (response.status >= 500) logFailure(request.method, url.pathname, response.status, correlationId);
  return response;
}

/** One line per failure, with what support needs to find the backend log — never a token or body. */
function logFailure(method: string, path: string, outcome: number | string, correlationId: string) {
  console.error(`[spring] ${method} ${path} → ${outcome} (correlationId ${correlationId})`);
}
