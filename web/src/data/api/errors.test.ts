import { describe, expect, it } from "vitest";
import { ApiError, NETWORK_CODES, parseRetryAfter } from "./errors";

describe("ApiError", () => {
  it("carries the backend's code, message and correlation id", () => {
    const e = new ApiError(409, {
      code: "PRODUCT.CODE_TAKEN",
      message: "product code MILK is already used",
      correlationId: "c-1",
    });
    expect(e.status).toBe(409);
    expect(e.code).toBe("PRODUCT.CODE_TAKEN");
    expect(e.message).toBe("product code MILK is already used");
    expect(e.correlationId).toBe("c-1");
  });

  it("maps field details to a first-error-per-field record for the form", () => {
    const e = new ApiError(400, {
      code: "COMMON.VALIDATION_FAILED",
      details: [
        { field: "code", issue: "must not be blank" },
        { field: "code", issue: "second issue ignored" },
        { field: "name", issue: "size must be between 1 and 200" },
        { issue: "not about a field" },
      ],
    });
    expect(e.fieldErrors()).toEqual({ code: "must not be blank", name: "size must be between 1 and 200" });
  });

  it("falls back to a code when the body is missing", () => {
    expect(new ApiError(401, null).code).toBe("COMMON.UNAUTHENTICATED");
    expect(new ApiError(502, undefined).code).toBe("COMMON.UNEXPECTED");
  });
});

describe("ApiError categories", () => {
  it("categorizes from status and code", () => {
    expect(new ApiError(409, { code: "COMMON.IDEMPOTENCY_KEY_CONFLICT" }).category).toBe(
      "idempotency_conflict",
    );
    expect(new ApiError(412, { code: "COMMON.VERSION_CONFLICT" }).category).toBe("stale");
    expect(new ApiError(500, null).category).toBe("server");
  });

  it("reads Retry-After and the correlation id header from the response", () => {
    const response = new Response("{}", {
      status: 429,
      headers: { "retry-after": "30", "x-correlation-id": "c-9" },
    });
    const e = ApiError.fromResponse(response, { code: "COMMON.RATE_LIMITED" });
    expect(e).toMatchObject({
      category: "rate_limited",
      retryAfter: 30,
      correlationId: "c-9",
      code: "COMMON.RATE_LIMITED",
    });
  });

  it("ignores a body that is not the backend's error shape", () => {
    const e = ApiError.fromResponse(new Response("<html>", { status: 500 }), "<html>");
    expect(e).toMatchObject({ code: "COMMON.UNEXPECTED", category: "server" });
  });

  it("turns a timeout into a network error with its own code", () => {
    const e = ApiError.network(new DOMException("t", "TimeoutError"), "c-1");
    expect(e).toMatchObject({
      status: 0,
      category: "network",
      code: NETWORK_CODES.timeout,
      correlationId: "c-1",
    });
    expect(e.isTransient).toBe(true);
  });

  it("turns a refused connection into a network error", () => {
    expect(ApiError.network(new TypeError("fetch failed")).code).toBe(NETWORK_CODES.unreachable);
  });

  it("knows whether the backend named fields", () => {
    expect(new ApiError(400, { code: "C", details: [{ field: "name", issue: "x" }] }).hasFieldErrors).toBe(
      true,
    );
    expect(new ApiError(400, { code: "C", details: [{ issue: "x" }] }).hasFieldErrors).toBe(false);
  });
});

describe("parseRetryAfter", () => {
  it("reads seconds and HTTP dates", () => {
    expect(parseRetryAfter("12")).toBe(12);
    expect(parseRetryAfter(null)).toBeUndefined();
    expect(parseRetryAfter("soon")).toBeUndefined();
    expect(parseRetryAfter(new Date(Date.now() + 5_000).toUTCString())).toBeGreaterThanOrEqual(4);
  });
});
