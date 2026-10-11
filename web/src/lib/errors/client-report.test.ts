import { describe, expect, it } from "vitest";
import { buildReport, routeOf, sanitizeReport } from "./client-report";

describe("sanitizeReport — what may reach the server log", () => {
  it("keeps the allow-listed fields", () => {
    expect(
      sanitizeReport({
        route: "/acme/sales/orders/abc",
        name: "ApiError",
        category: "server",
        code: "COMMON.UNEXPECTED",
        correlationId: "7e36f2bb-3264-400e-81c9-0d38f539eab8",
        digest: "123456",
      }),
    ).toEqual({
      route: "/acme/sales/orders/abc",
      name: "ApiError",
      category: "server",
      code: "COMMON.UNEXPECTED",
      correlationId: "7e36f2bb-3264-400e-81c9-0d38f539eab8",
      digest: "123456",
    });
  });

  it("drops everything else: message, stack, tokens, personal data", () => {
    const clean = sanitizeReport({
      route: "/acme/customers",
      name: "Error",
      message: "Customer Rahim 01711000555 not found",
      stack: "at secret (file.js:1)",
      accessToken: "eyJhbGciOi",
      cookie: "x",
    }) as Record<string, unknown>;
    expect(Object.keys(clean).sort()).toEqual(["name", "route"]);
    expect(JSON.stringify(clean)).not.toMatch(/Rahim|eyJ|secret|01711/);
  });

  it("a value that does not look like an identifier is dropped, so free text cannot ride in a field", () => {
    const clean = sanitizeReport({
      route: "/x",
      name: "Error",
      code: "Rahim called 01711 000 555",
      correlationId: "has spaces and ünïcode",
      digest: "<script>alert(1)</script>",
    })!;
    expect(clean.code).toBeUndefined();
    expect(clean.correlationId).toBeUndefined();
    expect(clean.digest).toBeUndefined();
  });

  it("the query string and fragment never reach the log", () => {
    expect(sanitizeReport({ route: "/acme/customers?phone=01711000555#top", name: "Error" })?.route).toBe(
      "/acme/customers",
    );
    expect(routeOf("/a/b?q=1")).toBe("/a/b");
  });

  it("no usable route, or not an object, is refused", () => {
    expect(sanitizeReport(null)).toBeNull();
    expect(sanitizeReport("text")).toBeNull();
    expect(sanitizeReport({ name: "Error" })).toBeNull();
    expect(sanitizeReport({ route: "https://evil.example/x", name: "Error" })).toBeNull();
    expect(sanitizeReport({ route: "/has space", name: "Error" })).toBeNull();
  });

  it("long values are cut", () => {
    const report = sanitizeReport({ route: "/" + "a".repeat(500), name: "E".repeat(500) })!;
    expect(report.route.length).toBeLessThanOrEqual(200);
    expect(report.name.length).toBeLessThanOrEqual(60);
  });
});

describe("buildReport", () => {
  it("takes the category, code and correlation id of an ApiError and the digest of a server error", () => {
    const apiError = Object.assign(new Error("boom"), {
      name: "ApiError",
      category: "server",
      code: "COMMON.UNEXPECTED",
      correlationId: "c-1",
    });
    expect(buildReport(apiError, "/acme/x?y=1")).toEqual({
      route: "/acme/x",
      name: "ApiError",
      category: "server",
      code: "COMMON.UNEXPECTED",
      correlationId: "c-1",
    });
    expect(buildReport(Object.assign(new Error("m"), { digest: "9988" }), "/a").digest).toBe("9988");
  });

  it("anything thrown, even a string, becomes a report", () => {
    expect(buildReport("just text", "/a")).toEqual({ route: "/a", name: "Error" });
    expect(buildReport(undefined, "/a")).toEqual({ route: "/a", name: "Error" });
  });
});
