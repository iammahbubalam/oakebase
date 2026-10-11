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
 * How long any server-side call to Spring may take before we give up (W-007). A hung backend must
 * not hang page renders; 10 s is far above a healthy response and short enough to show an error.
 */
export const BACKEND_TIMEOUT_MS = 10_000;
