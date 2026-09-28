/**
 * The backend's one error shape (docs/core/api/error-catalog.md). Branch on `code`, never on
 * `message` — the message is for a human reading a log and may change.
 */
export type ErrorDetail = { field?: string; issue: string };

export type ErrorBody = {
  code: string;
  message?: string;
  correlationId?: string;
  timestamp?: string;
  details?: ErrorDetail[];
};

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly correlationId?: string;
  readonly details: ErrorDetail[];

  constructor(status: number, body: Partial<ErrorBody> | null | undefined) {
    super(body?.message ?? `Request failed (${status})`);
    this.name = "ApiError";
    this.status = status;
    this.code = body?.code ?? (status === 401 ? "COMMON.UNAUTHENTICATED" : "COMMON.UNEXPECTED");
    this.correlationId = body?.correlationId;
    this.details = body?.details ?? [];
  }

  /** Field errors keyed by field name — feed straight into react-hook-form's `setError`. */
  fieldErrors(): Record<string, string> {
    const out: Record<string, string> = {};
    for (const d of this.details) {
      if (d.field && !out[d.field]) out[d.field] = d.issue;
    }
    return out;
  }
}

export function isApiError(e: unknown): e is ApiError {
  return e instanceof ApiError;
}
