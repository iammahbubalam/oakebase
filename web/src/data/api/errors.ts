import { categorize, isTransient, NO_RESPONSE, type ErrorCategory } from "@/lib/errors/category";
import type { DescribableError } from "@/lib/errors/describe";

/** An ApiError as plain data (see `toSnapshot`). */
export type ErrorSnapshot = DescribableError;

/**
 * The backend's one error shape (docs/core/api/error-catalog.md). Branch on `category` or `code`,
 * never on `message` — the message is for a human reading a log and may change.
 */
export type ErrorDetail = { field?: string; issue: string };

export type ErrorBody = {
  code: string;
  message?: string;
  correlationId?: string;
  timestamp?: string;
  details?: ErrorDetail[];
};

/** Codes for failures that never reached Spring, so Spring could not name them. */
export const NETWORK_CODES = { unreachable: "WEB.UNREACHABLE", timeout: "WEB.TIMEOUT" } as const;

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly category: ErrorCategory;
  readonly correlationId?: string;
  readonly details: ErrorDetail[];
  /** Seconds to wait, from the `Retry-After` header (429). */
  readonly retryAfter?: number;

  constructor(
    status: number,
    body: Partial<ErrorBody> | null | undefined,
    extra: { retryAfter?: number; correlationId?: string; cause?: unknown } = {},
  ) {
    super(body?.message ?? `Request failed (${status})`, { cause: extra.cause });
    this.name = "ApiError";
    this.status = status;
    this.code = body?.code ?? (status === 401 ? "COMMON.UNAUTHENTICATED" : "COMMON.UNEXPECTED");
    this.category = categorize(status, this.code);
    this.correlationId = body?.correlationId ?? extra.correlationId;
    this.details = body?.details ?? [];
    this.retryAfter = extra.retryAfter;
  }

  /** A request that got no answer: offline, DNS, refused, or our own timeout. */
  static network(cause: unknown, correlationId?: string): ApiError {
    const timeout =
      cause instanceof DOMException && (cause.name === "TimeoutError" || cause.name === "AbortError");
    return new ApiError(
      NO_RESPONSE,
      {
        code: timeout ? NETWORK_CODES.timeout : NETWORK_CODES.unreachable,
        message: timeout ? "The server did not answer in time." : "The server could not be reached.",
      },
      { cause, correlationId },
    );
  }

  /** Builds the error from a non-2xx response and its already-parsed body (if any). */
  static fromResponse(response: Response, body: unknown): ApiError {
    return new ApiError(response.status, isErrorBody(body) ? body : null, {
      retryAfter: parseRetryAfter(response.headers.get("retry-after")),
      correlationId: response.headers.get("x-correlation-id") ?? undefined,
    });
  }

  /** Whether the backend named the fields that failed — the form shows them next to the inputs. */
  get hasFieldErrors(): boolean {
    return this.details.some((d) => d.field);
  }

  /** Worth retrying a read automatically (never a write — rule E5). */
  get isTransient(): boolean {
    return isTransient(this.category);
  }

  /**
   * A plain copy that can cross from a Server Component to a Client Component (a class instance
   * cannot) and that `describe()` understands.
   */
  toSnapshot(): ErrorSnapshot {
    return {
      category: this.category,
      code: this.code,
      message: this.message,
      correlationId: this.correlationId,
      retryAfter: this.retryAfter,
      hasFieldErrors: this.hasFieldErrors,
    };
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

/**
 * Whether `fetch` itself failed: no answer (a `TypeError` — offline, DNS, refused) or aborted and
 * timed out (a `DOMException`). Only these become `network` errors. Anything else is rethrown as
 * it is — notably Next.js's own control-flow errors (dynamic rendering, redirect, notFound), which
 * must reach Next untouched.
 */
export function isFetchFailure(e: unknown): boolean {
  return e instanceof TypeError || e instanceof DOMException;
}

function isErrorBody(body: unknown): body is Partial<ErrorBody> {
  return typeof body === "object" && body !== null && typeof (body as ErrorBody).code === "string";
}

/** `Retry-After` in seconds (the backend sends seconds; an HTTP date is converted). */
export function parseRetryAfter(header: string | null): number | undefined {
  if (!header) return undefined;
  const seconds = Number(header);
  if (Number.isFinite(seconds) && seconds >= 0) return Math.ceil(seconds);
  const date = Date.parse(header);
  return Number.isNaN(date) ? undefined : Math.max(0, Math.ceil((date - Date.now()) / 1000));
}
