/**
 * What kind of failure an error is — the thing code branches on, never the message
 * (docs/web/architecture/errors-and-recovery.md). One category per row of that table.
 */
export type ErrorCategory =
  | "network"
  | "unauthenticated"
  | "forbidden"
  | "not_found"
  | "validation"
  | "conflict"
  | "idempotency_conflict"
  | "stale"
  | "unprocessable"
  | "precondition_required"
  | "rate_limited"
  | "busy"
  | "server";

/** Status 0 means the request never got an answer (offline, DNS, timeout). */
export const NO_RESPONSE = 0;

/**
 * The category of a backend answer. The statuses are the ones Spring really returns
 * (`GlobalExceptionHandler.statusFor`); anything else is treated as a server failure.
 */
export function categorize(status: number, code: string): ErrorCategory {
  switch (status) {
    case NO_RESPONSE:
      return "network";
    case 400:
      return "validation";
    case 401:
      return "unauthenticated";
    case 403:
      return "forbidden";
    case 404:
      return "not_found";
    case 409:
      return code === "COMMON.IDEMPOTENCY_KEY_CONFLICT" ? "idempotency_conflict" : "conflict";
    case 412:
      return "stale";
    case 422:
      return "unprocessable";
    case 428:
      return "precondition_required";
    case 429:
      return "rate_limited";
    case 502:
    case 504:
      // Only our proxy route answers these: Spring could not be reached, or did not answer in time.
      return "network";
    case 503:
      return "busy";
    default:
      // 405, 406, 415 are our own malformed requests; 500 and anything unknown are server faults.
      // Both are "something went wrong — quote the correlation id".
      return "server";
  }
}

/** Failures worth retrying automatically for a read (never for a write — rule E5). */
export function isTransient(category: ErrorCategory): boolean {
  return category === "network" || category === "busy" || category === "server";
}
