# Errors and recovery

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`).

## One error model

Every non-2xx answer from Spring has one body (`docs/core/api/error-catalog.md`, 208 codes):

```json
{
  "code": "SALES.CREDIT_LIMIT_EXCEEDED",
  "message": "…",
  "correlationId": "01931a…",
  "timestamp": "…",
  "details": [{ "field": "lines[0].quantity", "issue": "…" }]
}
```

The web app turns it into one type, `ApiError` (`data/api/errors.ts`, exists): `status`, `code`,
`message`, `correlationId`, `details`, and — to add in W-006 — a **category** and `retryAfter`.
Code branches on `category` or `code`, **never on `message`** (the catalog: "the message is written
for a human reading a log and may change at any time").

A `fetch` that never reached Spring (offline, DNS, timeout) becomes an `ApiError` with category
`network` and no `code` from the backend.

## Categories → what the user sees → how they recover

The statuses are the ones Spring really returns (`GlobalExceptionHandler.statusFor`).

| Category                | Status / code                                                                             | User sees                                               | Recovery                                                                                                                                                                                                  |
| ----------------------- | ----------------------------------------------------------------------------------------- | ------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `network`               | no response / timeout; 502 `WEB.UNREACHABLE` / 504 `WEB.TIMEOUT` from our proxy (ADR-028) | "Can't reach the server."                               | Retry button; form input kept. Queries retry once on their own.                                                                                                                                           |
| `unauthenticated`       | 401 `COMMON.UNAUTHENTICATED`, `IDENTITY.INVALID_SESSION`                                  | nothing — full reload to `/login?next=…`                | sign in again                                                                                                                                                                                             |
| `forbidden`             | 403 `COMMON.FORBIDDEN`, `IDENTITY.CANNOT_ASSIGN_TO_SELF`, …                               | "You don't have permission to do this here."            | none; the button should have been hidden — report it (a `can()` mismatch). A `COMMON.FORBIDDEN` or any 404 on a write also raises one calm toast and redraws the page once (G3, `data/query/mutation.ts`) |
| `not_found`             | 404                                                                                       | "Not found, or not available to you."                   | back to the list                                                                                                                                                                                          |
| `validation`            | 400 with `details[].field`                                                                | errors next to the fields                               | fix and resubmit (same Idempotency-Key is fine — nothing was created)                                                                                                                                     |
| `validation` (no field) | 400 `COMMON.INVALID_CURSOR`, `COMMON.VALIDATION_FAILED` without details                   | "Something in the request was not accepted." + code     | for a cursor: restart the list from the top                                                                                                                                                               |
| `conflict`              | 409 business rule (`…CODE_TAKEN`, `…NOT_DRAFT`, `…INSUFFICIENT_STOCK`)                    | the backend's message, plainly                          | reload the record; nothing was saved                                                                                                                                                                      |
| `idempotency_conflict`  | 409 `COMMON.IDEMPOTENCY_KEY_CONFLICT`                                                     | "Still saving your previous attempt…"                   | wait, retry **with the same key**                                                                                                                                                                         |
| `stale`                 | 412 `COMMON.VERSION_CONFLICT`                                                             | "This record was changed by someone else."              | "Reload" (shows the latest; the user re-applies); the form keeps their input until then                                                                                                                   |
| `unprocessable`         | 422 (e.g. posting into a closed period)                                                   | the backend's message                                   | change the input (e.g. the date)                                                                                                                                                                          |
| `precondition_required` | 428 `COMMON.PRECONDITION_REQUIRED`, `COMMON.IDEMPOTENCY_KEY_REQUIRED`                     | "Something went wrong on our side." + correlationId     | none for the user — this is **our** bug (a missing header); reported                                                                                                                                      |
| `rate_limited`          | 429 `COMMON.RATE_LIMITED` (+ `Retry-After`)                                               | "Too many attempts — wait N seconds."                   | automatic re-enable after `Retry-After`                                                                                                                                                                   |
| `busy`                  | 503 `COMMON.CONCURRENT_CONTENTION`                                                        | "The system is busy with the same records — try again." | retry, same key                                                                                                                                                                                           |
| `server`                | 500 `COMMON.UNEXPECTED`, anything else                                                    | "Something went wrong." + `correlationId` to quote      | retry; if it repeats, give the id to support                                                                                                                                                              |

The mapping is a **pure function** (`lib/errors/describe.ts`: `describe(error) → {title, detail,
action}`) with a unit test per row (rule L2).

## Where errors surface

| Where it fails                       | Mechanism                                                                                                                                                                              |
| ------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Server loader while rendering a page | through `attempt()` (ADR-031): 404 → `not-found.tsx`, 401 → /login, any other ApiError → the page renders `ErrorState` itself; only a bug reaches `error.tsx` (generic words + digest) |
| A section inside a page              | its own error boundary (`catchError` from `next/error`, or a segment) so the rest of the page stays usable                                                                             |
| Client query (load more, filter)     | inline in the component: keep loaded rows, show the error + retry in the footer (rule G4)                                                                                              |
| Mutation                             | inline in the form or dialog; field errors onto fields; never a silent failure                                                                                                         |
| Anything uncaught at the root        | `app/global-error.tsx` (its own `<html>`)                                                                                                                                              |

Error boundaries do not catch errors in event handlers (Next docs, `error-handling.md`), which is
why mutations handle their errors explicitly.

## Recovery rules

1. **Failure keeps the user's work** (rule G5): form input, filters, scroll position and loaded
   rows survive an error.
2. **Background work never destroys usable UI** (rule G4): a refetch that fails keeps the old data
   visible with a small "couldn't refresh" note.
3. **Every unexpected error shows the `correlationId`** (rule M1), copyable, so support can find the
   backend log line.
4. **Nothing auto-retries a write.** Retrying is a user decision, with the same Idempotency-Key.
5. **No state without UI** (rule G3): every async view defines loading, empty, error, success,
   refreshing and no-permission — see `ui-ux-patterns.md`.
