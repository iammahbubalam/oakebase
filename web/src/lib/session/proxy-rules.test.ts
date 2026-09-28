import { describe, expect, it } from "vitest";
import { correlationIdFor, FORWARDED_REQUEST_HEADERS, pickHeaders, proxiedPath } from "./proxy-rules";

describe("proxiedPath", () => {
  it("allows /api/v1/…", () => {
    expect(proxiedPath(["api", "v1", "me"])).toBe("/api/v1/me");
    expect(proxiedPath(["api", "v1", "products", "0192-a"])).toBe("/api/v1/products/0192-a");
  });

  it("refuses the auth endpoints — sign-in, refresh and sign-out are ours", () => {
    expect(proxiedPath(["api", "v1", "auth", "refresh"])).toBeNull();
    expect(proxiedPath(["api", "v1", "auth", "logout"])).toBeNull();
  });

  it("refuses anything outside /api/v1 (actuator, docs, other versions)", () => {
    expect(proxiedPath(["actuator", "health"])).toBeNull();
    expect(proxiedPath(["v3", "api-docs"])).toBeNull();
    expect(proxiedPath(["api", "v2", "me"])).toBeNull();
    expect(proxiedPath(["api", "v1"])).toBeNull();
  });

  it("refuses dot segments and encodes the rest", () => {
    expect(proxiedPath(["api", "v1", "..", "actuator"])).toBeNull();
    expect(proxiedPath(["api", "v1", "products", "a/b"])).toBe("/api/v1/products/a%2Fb");
  });
});

describe("headers", () => {
  it("never invents an Idempotency-Key", () => {
    const out = pickHeaders(
      new Headers({ "content-type": "application/json", cookie: "x" }),
      FORWARDED_REQUEST_HEADERS,
    );
    expect(out.has("idempotency-key")).toBe(false);
    expect(out.has("cookie")).toBe(false);
    expect(out.get("content-type")).toBe("application/json");
  });

  it("forwards the client's Idempotency-Key and If-Match unchanged", () => {
    const out = pickHeaders(
      new Headers({ "idempotency-key": "k-1", "if-match": '"3"' }),
      FORWARDED_REQUEST_HEADERS,
    );
    expect(out.get("idempotency-key")).toBe("k-1");
    expect(out.get("if-match")).toBe('"3"');
  });

  it("keeps a well-formed correlation id and replaces anything else", () => {
    expect(correlationIdFor("abc-123")).toBe("abc-123");
    expect(correlationIdFor(null)).toMatch(/^[0-9a-f-]{36}$/);
    expect(correlationIdFor("bad\nvalue")).toMatch(/^[0-9a-f-]{36}$/);
    expect(correlationIdFor("x".repeat(65))).toMatch(/^[0-9a-f-]{36}$/);
  });
});
