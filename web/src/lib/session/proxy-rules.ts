import "server-only";

/**
 * The rules of the browser's one door to Spring (`app/api/backend/[...path]`), as pure functions so
 * each is unit-tested (W-008). The route handler only wires them together.
 */

/**
 * Which Spring path a proxied request may reach: `/api/v1/…` only, never `/api/v1/auth/…` (sign-in,
 * refresh and sign-out belong to our own routes and `proxy.ts`, which own the cookies). Anything
 * else is a 404 with the backend's own code, so it looks like any unknown endpoint.
 */
export function proxiedPath(segments: string[]): string | null {
  if (segments.length < 3 || segments[0] !== "api" || segments[1] !== "v1") return null;
  if (segments[2] === "auth") return null;
  if (segments.some((s) => s === "" || s === "." || s === "..")) return null;
  return "/" + segments.map(encodeURIComponent).join("/");
}

/** Request headers passed to Spring. No Idempotency-Key is invented here: the client sends one per intent (rule E1). */
export const FORWARDED_REQUEST_HEADERS = ["content-type", "accept", "if-match", "idempotency-key"] as const;

/** Response headers passed back to the browser. */
export const FORWARDED_RESPONSE_HEADERS = [
  "content-type",
  "etag",
  "location",
  "retry-after",
  "x-correlation-id",
] as const;

/** The same alphabet and length the backend accepts (CorrelationIdFilter); anything else is replaced. */
const CORRELATION_ID = /^[A-Za-z0-9._:-]{1,64}$/;

/** The browser's correlation id if it is well-formed, otherwise a new one — so every call is traceable. */
export function correlationIdFor(incoming: string | null): string {
  return incoming && CORRELATION_ID.test(incoming) ? incoming : crypto.randomUUID();
}

export function pickHeaders(from: Headers, names: readonly string[]): Headers {
  const out = new Headers();
  for (const name of names) {
    const value = from.get(name);
    if (value) out.set(name, value);
  }
  return out;
}

export const isWrite = (method: string) => method !== "GET" && method !== "HEAD";
