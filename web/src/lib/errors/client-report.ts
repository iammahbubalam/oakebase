/**
 * What the browser tells our server about an unexpected error (ADR-017, W-080). **Allow-listed fields only**:
 * where it happened, what kind of error, and the references that let support find the server log line. Never the
 * message (it may quote user input), the stack, a token, a cookie or any record. The server re-sanitizes whatever it
 * receives with the same function, so a hand-made request cannot smuggle other fields into the log.
 */
export type ClientErrorReport = {
  /** The page path with ids, never the query string (`/acme/sales/orders/abc`, not `?customer=…`). */
  route: string;
  /** The error's class: `Error`, `TypeError`, `ApiError`… */
  name: string;
  /** The backend's category/code when the error is an ApiError (`server`, `COMMON.UNEXPECTED`). */
  category?: string;
  code?: string;
  correlationId?: string;
  /** Next's digest: the key of the matching server-side log line. */
  digest?: string;
};

const SHORT = 120;
const SAFE = /^[A-Za-z0-9._:/@[\]-]*$/;

function field(value: unknown, max = SHORT): string | undefined {
  if (typeof value !== "string") return undefined;
  const trimmed = value.trim().slice(0, max);
  return trimmed !== "" && SAFE.test(trimmed) ? trimmed : undefined;
}

/** The path of a URL or path string without query or fragment, shortened. */
export function routeOf(location: string): string {
  const path = location.split(/[?#]/)[0] ?? "";
  return path.slice(0, 200) || "/";
}

/** Keeps the allow-listed fields that look like identifiers; drops everything else. `null` when there is no usable route. */
export function sanitizeReport(input: unknown): ClientErrorReport | null {
  if (typeof input !== "object" || input === null) return null;
  const raw = input as Record<string, unknown>;
  const route = typeof raw.route === "string" ? routeOf(raw.route) : "";
  if (!route.startsWith("/") || !SAFE.test(route)) return null;
  const report: ClientErrorReport = { route, name: field(raw.name, 60) ?? "Error" };
  const category = field(raw.category, 40);
  const code = field(raw.code, 80);
  const correlationId = field(raw.correlationId, 64);
  const digest = field(raw.digest, 64);
  if (category) report.category = category;
  if (code) report.code = code;
  if (correlationId) report.correlationId = correlationId;
  if (digest) report.digest = digest;
  return report;
}

/** The report for an error caught by a boundary on `location`. */
export function buildReport(error: unknown, location: string): ClientErrorReport {
  const e = (typeof error === "object" && error !== null ? error : {}) as Record<string, unknown>;
  return (
    sanitizeReport({
      route: location,
      name: typeof e.name === "string" ? e.name : "Error",
      category: e.category,
      code: e.code,
      correlationId: e.correlationId,
      digest: e.digest,
    }) ?? { route: "/", name: "Error" }
  );
}
