import { describe, expect, it } from "vitest";
import { buildCsp, newNonce } from "./csp";

const directive = (csp: string, name: string) =>
  csp.split("; ").find((d) => d.startsWith(name + " ") || d === name);

describe("buildCsp", () => {
  const prod = buildCsp({ nonce: "abc123", development: false });

  it("scripts run only with this request's nonce; nothing is allowed from another origin", () => {
    expect(directive(prod, "script-src")).toBe("script-src 'self' 'nonce-abc123' 'strict-dynamic'");
    // The one outside origin is a picture host: OpenStreetMap's tiles for the customer map picker, as images only.
    expect(prod.match(/https?:\/\/[^\s;]+/g)).toEqual(["https://tile.openstreetmap.org"]);
    expect(directive(prod, "img-src")).toBe("img-src 'self' blob: data: https://tile.openstreetmap.org");
    expect(directive(prod, "connect-src")).toBe("connect-src 'self'");
    expect(directive(prod, "default-src")).toBe("default-src 'self'");
  });

  it("'unsafe-eval' exists in development only", () => {
    expect(prod).not.toContain("unsafe-eval");
    expect(buildCsp({ nonce: "n", development: true })).toContain("'unsafe-eval'");
  });

  it("inline script is never allowed; inline style is (it cannot run code)", () => {
    expect(directive(prod, "script-src")).not.toContain("unsafe-inline");
    expect(directive(prod, "style-src")).toBe("style-src 'self' 'unsafe-inline'");
  });

  it("nobody frames the app, plugins are off, forms and base stay on this origin", () => {
    expect(directive(prod, "frame-ancestors")).toBe("frame-ancestors 'none'");
    expect(directive(prod, "object-src")).toBe("object-src 'none'");
    expect(directive(prod, "form-action")).toBe("form-action 'self'");
    expect(directive(prod, "base-uri")).toBe("base-uri 'self'");
    expect(directive(prod, "default-src")).toBe("default-src 'self'");
  });
});

describe("newNonce", () => {
  it("is different every time and looks like base64", () => {
    const a = newNonce();
    expect(a).not.toBe(newNonce());
    expect(a).toMatch(/^[A-Za-z0-9+/=]+$/);
    expect(a.length).toBeGreaterThanOrEqual(24);
  });
});
