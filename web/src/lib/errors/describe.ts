import type { ErrorCategory } from "./category";

/** What an error looks like to this function — `ApiError` fits it; so does anything else that has these. */
export type DescribableError = {
  category: ErrorCategory;
  code: string;
  /** The backend's message: shown only where the table says so (business-rule conflicts). */
  message?: string;
  correlationId?: string;
  /** Seconds, from `Retry-After`. */
  retryAfter?: number;
  /** Whether the backend named the fields that failed validation. */
  hasFieldErrors?: boolean;
};

/**
 * The one recovery the UI offers for an error:
 * - `retry`: try again (a write keeps its Idempotency-Key)
 * - `sign_in`: the session is gone; reload to the login page
 * - `reload`: fetch the latest version of the record
 * - `back`: go back to the list
 * - `fix_input`: correct the form and submit again
 * - `wait`: the button comes back after `retryAfter` seconds
 * - `none`: nothing the user can do; they quote the correlation id
 */
export type RecoveryAction = "retry" | "sign_in" | "reload" | "back" | "fix_input" | "wait" | "none";

export type ErrorDescription = {
  title: string;
  detail?: string;
  action: RecoveryAction;
  /** Show the correlation id, copyable, so support can find the backend log line (rule M1). */
  showCorrelationId: boolean;
};

const SERVER_FAULT = "Something went wrong on our side.";

/** Raised by `allPages` when a list does not end within its page limit: not a fault, the list needs narrowing. */
export const LIST_TOO_LONG = "WEB.LIST_TOO_LONG";

/**
 * Turns an error into what the user sees and how they recover — the table in
 * docs/web/architecture/errors-and-recovery.md, row by row. Pure: no React, no side effects.
 * Anything that is not a {@link DescribableError} (a bug, a thrown string) is a server fault.
 */
export function describe(error: unknown): ErrorDescription {
  if (!isDescribable(error)) {
    return { title: "Something went wrong.", action: "retry", showCorrelationId: false };
  }
  const { category, code, message } = error;
  if (code === LIST_TOO_LONG) {
    return {
      title: "There are too many to list at once.",
      detail: "Narrow the list with the supplier or customer filter.",
      action: "none",
      showCorrelationId: false,
    };
  }
  switch (category) {
    case "network":
      return {
        title: "Can't reach the server.",
        detail: "Check the connection and try again. Nothing you typed is lost.",
        action: "retry",
        showCorrelationId: false,
      };
    case "unauthenticated":
      return {
        title: "Your session has ended.",
        detail: "Sign in again to continue.",
        action: "sign_in",
        showCorrelationId: false,
      };
    case "forbidden":
      return { title: "You don't have permission to do this here.", action: "none", showCorrelationId: true };
    case "not_found":
      return { title: "Not found, or not available to you.", action: "back", showCorrelationId: false };
    case "validation":
      if (error.hasFieldErrors) {
        return { title: "Check the highlighted fields.", action: "fix_input", showCorrelationId: false };
      }
      if (code === "COMMON.INVALID_CURSOR") {
        return {
          title: "This list has changed.",
          detail: "Start again from the top.",
          action: "reload",
          showCorrelationId: false,
        };
      }
      return {
        title: "Something in the request was not accepted.",
        detail: code,
        action: "fix_input",
        showCorrelationId: true,
      };
    case "conflict":
      return {
        title: message ?? "This can't be done in the record's current state.",
        detail: "Nothing was saved.",
        action: "reload",
        showCorrelationId: false,
      };
    case "idempotency_conflict":
      return {
        title: "Your previous attempt may already be saved.",
        detail:
          "Check the list before trying again. If it is not there, save again — that sends it as a new attempt.",
        action: "retry",
        showCorrelationId: false,
      };
    case "stale":
      return {
        title: "This record was changed by someone else.",
        detail: "Reload to see the latest version, then apply your change again.",
        action: "reload",
        showCorrelationId: false,
      };
    case "unprocessable":
      return { title: message ?? "This input can't be used.", action: "fix_input", showCorrelationId: false };
    case "precondition_required":
      // A missing Idempotency-Key or If-Match is our bug, never the user's.
      return {
        title: SERVER_FAULT,
        detail: "Please report it with the reference below.",
        action: "none",
        showCorrelationId: true,
      };
    case "rate_limited":
      return {
        title: "Too many attempts.",
        detail: error.retryAfter
          ? `Wait ${error.retryAfter} seconds and try again.`
          : "Wait a moment and try again.",
        action: "wait",
        showCorrelationId: false,
      };
    case "busy":
      return {
        title: "The system is busy with the same records.",
        detail: "Try again in a moment — it will not be saved twice.",
        action: "retry",
        showCorrelationId: false,
      };
    case "server":
      return {
        title: SERVER_FAULT,
        detail: "Try again. If it keeps happening, give support the reference below.",
        action: "retry",
        showCorrelationId: true,
      };
  }
}

function isDescribable(error: unknown): error is DescribableError {
  return (
    typeof error === "object" &&
    error !== null &&
    typeof (error as DescribableError).category === "string" &&
    typeof (error as DescribableError).code === "string"
  );
}
