import "server-only";

/** Base URL of the Spring API, server-side only — the browser never talks to it directly. */
export function apiBaseUrl(): string {
  const url = process.env.OAKEBASE_API_URL;
  if (!url) {
    throw new Error("OAKEBASE_API_URL is not set — see web/.env.example");
  }
  return url.replace(/\/+$/, "");
}

export const isProduction = process.env.NODE_ENV === "production";
export const isDevelopment = process.env.NODE_ENV === "development";

/** `CSP_MODE=report-only` reports violations without blocking (a rollout step); anything else enforces (W-079). */
export const cspReportOnly = process.env.CSP_MODE === "report-only";

/**
 * Whether the `X-Forwarded-For` of an incoming request is passed on to Spring as the caller's address (ADR-033). On by
 * default because the documented deployment puts a reverse proxy in front that **overwrites** the header. Set
 * `TRUST_PROXY=0` when this app is reachable directly (no proxy): a browser could otherwise pick its own rate-limit
 * bucket. Spring then sees this server's own address for everyone — one shared bucket — which is the safe failure.
 */
export const trustProxy = process.env.TRUST_PROXY !== "0";

/**
 * How long any server-side call to Spring may take before we give up (W-007). A hung backend must
 * not hang page renders; 10 s is far above a healthy response and short enough to show an error.
 */
export const BACKEND_TIMEOUT_MS = 10_000;
