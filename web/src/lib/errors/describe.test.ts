import { describe as suite, expect, it } from "vitest";
import { categorize, isTransient, type ErrorCategory } from "./category";
import { describe, type DescribableError } from "./describe";

const error = (category: ErrorCategory, extra: Partial<DescribableError> = {}): DescribableError => ({
  category,
  code: "X.Y",
  ...extra,
});

// Every status GlobalExceptionHandler.statusFor returns, plus "no answer" (0).
suite("categorize", () => {
  it.each([
    [0, "WEB.TIMEOUT", "network"],
    [400, "COMMON.VALIDATION_FAILED", "validation"],
    [401, "COMMON.UNAUTHENTICATED", "unauthenticated"],
    [401, "IDENTITY.INVALID_SESSION", "unauthenticated"],
    [403, "COMMON.FORBIDDEN", "forbidden"],
    [404, "CATALOG.PRODUCT_NOT_FOUND", "not_found"],
    [405, "COMMON.METHOD_NOT_ALLOWED", "server"],
    [406, "COMMON.NOT_ACCEPTABLE", "server"],
    [409, "CATALOG.PRODUCT_CODE_TAKEN", "conflict"],
    [409, "COMMON.IDEMPOTENCY_KEY_CONFLICT", "idempotency_conflict"],
    [412, "COMMON.VERSION_CONFLICT", "stale"],
    [415, "COMMON.UNSUPPORTED_MEDIA_TYPE", "server"],
    [422, "ACCOUNTING.PERIOD_CLOSED", "unprocessable"],
    [428, "COMMON.IDEMPOTENCY_KEY_REQUIRED", "precondition_required"],
    [429, "COMMON.RATE_LIMITED", "rate_limited"],
    [500, "COMMON.UNEXPECTED", "server"],
    [502, "WEB.UNREACHABLE", "network"],
    [504, "WEB.TIMEOUT", "network"],
    [503, "COMMON.CONCURRENT_CONTENTION", "busy"],
  ])("%i %s → %s", (status, code, category) => {
    expect(categorize(status, code)).toBe(category);
  });

  it("retries reads only for network, busy and server failures", () => {
    const transient = (["network", "busy", "server", "conflict", "not_found", "stale"] as const).filter(
      isTransient,
    );
    expect(transient).toEqual(["network", "busy", "server"]);
  });
});

// One case per row of the table in docs/web/architecture/errors-and-recovery.md.
suite("describe", () => {
  it("network → can't reach the server, retry, input kept", () => {
    expect(describe(error("network"))).toMatchObject({ title: "Can't reach the server.", action: "retry" });
  });

  it("unauthenticated → sign in again", () => {
    expect(describe(error("unauthenticated")).action).toBe("sign_in");
  });

  it("forbidden → no permission, no recovery, reference shown (a can() mismatch to report)", () => {
    expect(describe(error("forbidden"))).toMatchObject({
      title: "You don't have permission to do this here.",
      action: "none",
      showCorrelationId: true,
    });
  });

  it("not_found → not found or not yours (rule F5), back to the list", () => {
    expect(describe(error("not_found"))).toMatchObject({
      title: "Not found, or not available to you.",
      action: "back",
    });
  });

  it("validation with field errors → fix the highlighted fields", () => {
    expect(describe(error("validation", { hasFieldErrors: true }))).toMatchObject({
      title: "Check the highlighted fields.",
      action: "fix_input",
    });
  });

  it("validation without fields → not accepted, with the code", () => {
    expect(describe(error("validation", { code: "COMMON.VALIDATION_FAILED" }))).toMatchObject({
      title: "Something in the request was not accepted.",
      detail: "COMMON.VALIDATION_FAILED",
      showCorrelationId: true,
    });
  });

  it("invalid cursor → restart the list from the top", () => {
    expect(describe(error("validation", { code: "COMMON.INVALID_CURSOR" })).action).toBe("reload");
  });

  it("conflict → the backend's message, plainly; nothing was saved", () => {
    const d = describe(error("conflict", { message: "Product code MILK is already used." }));
    expect(d).toMatchObject({
      title: "Product code MILK is already used.",
      detail: "Nothing was saved.",
      action: "reload",
    });
  });

  it("idempotency conflict → check the list first; saving again is a new attempt", () => {
    expect(
      describe(error("idempotency_conflict", { code: "COMMON.IDEMPOTENCY_KEY_CONFLICT" })),
    ).toMatchObject({
      title: "Your previous attempt may already be saved.",
      action: "retry",
    });
  });

  it("stale (412) → changed by someone else, reload", () => {
    expect(describe(error("stale"))).toMatchObject({
      title: "This record was changed by someone else.",
      action: "reload",
    });
  });

  it("unprocessable (422) → the backend's message, change the input", () => {
    expect(describe(error("unprocessable", { message: "The period is closed." }))).toMatchObject({
      title: "The period is closed.",
      action: "fix_input",
    });
  });

  it("precondition required (428) → our bug, reported with the reference", () => {
    expect(describe(error("precondition_required"))).toMatchObject({
      title: "Something went wrong on our side.",
      action: "none",
      showCorrelationId: true,
    });
  });

  it("rate limited → wait N seconds", () => {
    expect(describe(error("rate_limited", { retryAfter: 42 }))).toMatchObject({
      detail: "Wait 42 seconds and try again.",
      action: "wait",
    });
  });

  it("busy (503) → try again, same key", () => {
    expect(describe(error("busy")).action).toBe("retry");
  });

  it("server → something went wrong, quote the reference", () => {
    expect(describe(error("server"))).toMatchObject({ action: "retry", showCorrelationId: true });
  });

  it("anything that is not an API error → a generic failure, never a crash", () => {
    expect(describe(new TypeError("x"))).toMatchObject({ title: "Something went wrong.", action: "retry" });
    expect(describe("thrown string")).toMatchObject({ action: "retry" });
    expect(describe(null)).toMatchObject({ action: "retry" });
  });
});

suite("a list that is too long to show whole", () => {
  it("tells the user to narrow it — it is not a fault and not a retry", () => {
    const d = describe({ category: "unprocessable", code: "WEB.LIST_TOO_LONG" });
    expect(d.title).toBe("There are too many to list at once.");
    expect(d.detail).toMatch(/filter/);
    expect(d.action).toBe("none");
  });
});
