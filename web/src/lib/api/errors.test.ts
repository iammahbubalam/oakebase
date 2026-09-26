import { describe, expect, it } from "vitest";
import { ApiError } from "./errors";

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
