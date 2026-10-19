import { NextRequest } from "next/server";
import { afterEach, describe, expect, it, vi } from "vitest";

const ensureFreshSession = vi.fn();
vi.mock("@/lib/session/refresh", () => ({
  ensureFreshSession: (...args: unknown[]) => ensureFreshSession(...args),
}));

const { proxy, config } = await import("./proxy");

const request = (path: string, cookie = "", headers: Record<string, string> = {}) =>
  new NextRequest(`http://localhost:3000${path}`, { headers: { ...(cookie ? { cookie } : {}), ...headers } });

describe("proxy (route guard + the one refresh point)", () => {
  afterEach(() => ensureFreshSession.mockReset());

  it("sends a page without a session to /login?next=…", async () => {
    const res = await proxy(request("/catalog/products?q=milk"));
    expect(res.headers.get("location")).toBe(
      "http://localhost:3000/login?next=%2Fcatalog%2Fproducts%3Fq%3Dmilk",
    );
  });

  it("answers 401 to an API call without a session", async () => {
    const res = await proxy(request("/api/backend/api/v1/me"));
    expect(res.status).toBe(401);
  });

  it("sends /login with a session home", async () => {
    const res = await proxy(request("/login", "oke_rt=r1"));
    expect(res.headers.get("location")).toBe("http://localhost:3000/");
  });

  it("lets a fresh session through untouched", async () => {
    ensureFreshSession.mockResolvedValue({ kind: "fresh" });
    const res = await proxy(request("/", "oke_at=a1; oke_rt=r1; oke_dev=d1"));
    expect(res.headers.get("x-middleware-next")).toBe("1");
    expect(res.cookies.getAll()).toEqual([]);
    expect(ensureFreshSession).toHaveBeenCalledWith(
      { accessToken: "a1", refreshToken: "r1", deviceId: "d1" },
      expect.any(Number),
      undefined,
      { forwardedFor: undefined, userAgent: undefined },
    );
  });

  it("hands rotated tokens to this request and to the browser", async () => {
    ensureFreshSession.mockResolvedValue({
      kind: "rotated",
      tokens: { accessToken: "a2", refreshToken: "r2" },
    });
    const res = await proxy(request("/api/backend/api/v1/me", "oke_rt=r1; oke_dev=d1"));
    // to the browser
    expect(res.cookies.get("oke_at")?.value).toBe("a2");
    expect(res.cookies.get("oke_rt")?.value).toBe("r2");
    // to the rest of this request (Next's request-header override)
    expect(res.headers.get("x-middleware-request-cookie")).toContain("oke_at=a2");
    expect(res.headers.get("x-middleware-request-cookie")).toContain("oke_rt=r2");
  });

  it("signs out a session the backend has ended", async () => {
    ensureFreshSession.mockResolvedValue({ kind: "lost" });
    const page = await proxy(request("/sales", "oke_rt=r1"));
    expect(page.headers.get("location")).toBe("http://localhost:3000/login?next=%2Fsales");
    expect(page.cookies.get("oke_rt")?.value).toBe("");
    const api = await proxy(request("/api/backend/api/v1/me", "oke_rt=r1"));
    expect(api.status).toBe(401);
    expect(api.cookies.get("oke_at")?.value).toBe("");
  });

  it("keeps the session when the backend is merely unavailable", async () => {
    ensureFreshSession.mockResolvedValue({ kind: "unavailable" });
    const res = await proxy(request("/", "oke_rt=r1"));
    expect(res.headers.get("x-middleware-next")).toBe("1");
    expect(res.cookies.getAll()).toEqual([]);
  });

  it("does not guard our own API routes except the backend door: error reports work without a session", () => {
    const page = new RegExp(`^${config.matcher[1]!}$`);
    expect(page.test("/api/client-errors")).toBe(false);
    expect(page.test("/api/auth/login")).toBe(false);
    expect(page.test("/catalog/products")).toBe(true);
    expect(config.matcher[0]).toBe("/api/backend/:path*");
  });

  it("answers every page with a Content-Security-Policy carrying a fresh nonce, and renders with it", async () => {
    ensureFreshSession.mockResolvedValue({ kind: "fresh" });
    const a = await proxy(request("/catalog/products", "oke_rt=r1"));
    const b = await proxy(request("/catalog/products", "oke_rt=r1"));
    const policy = a.headers.get("content-security-policy")!;
    expect(policy).toMatch(/script-src 'self' 'nonce-[^']+' 'strict-dynamic'/);
    expect(policy).toContain("frame-ancestors 'none'");
    expect(policy).not.toBe(b.headers.get("content-security-policy")); // the nonce differs per request
  });

  it("the sign-in page gets the policy too", async () => {
    const res = await proxy(request("/login"));
    expect(res.headers.get("content-security-policy")).toContain("default-src 'self'");
  });

  describe("what the edge in front of the app says about the visitor's scheme", () => {
    const visitor = (scheme: string) => ({ "cf-visitor": JSON.stringify({ scheme }) });

    it("redirects a visitor who reached Cloudflare over plain http, to the host they asked for", async () => {
      const res = await proxy(request("/login", "", { ...visitor("http"), host: "erp.example.com" }));
      expect(res.status).toBe(307);
      expect(res.headers.get("location")).toBe("https://erp.example.com/login");
    });

    it("does not redirect a request that carries no proxy signal at all: a health probe, curl, the e2e suite", async () => {
      const res = await proxy(request("/login"));
      expect(res.status).toBe(200);
      expect(res.headers.get("location")).toBeNull();
      expect(res.headers.get("strict-transport-security")).toBeNull();
    });

    it("ignores X-Forwarded-Proto: http — the server writes that header itself on every plain request", async () => {
      const res = await proxy(request("/login", "", { "x-forwarded-proto": "http" }));
      expect(res.status).toBe(200);
      expect(res.headers.get("location")).toBeNull();
    });

    it("adds HSTS when the request reached the edge over https (Cloudflare or any proxy that says so)", async () => {
      for (const headers of [
        visitor("https"),
        { "x-forwarded-proto": "https" },
        { "x-forwarded-proto": "https, http" },
      ]) {
        const res = await proxy(request("/login", "", headers));
        expect(res.headers.get("strict-transport-security")).toBe("max-age=31536000; includeSubDomains");
      }
    });

    it("ignores a CF-Visitor header that is not what Cloudflare sends", async () => {
      for (const value of ["not json", "{}", '{"scheme":"ftp"}', "null"]) {
        const res = await proxy(request("/login", "", { "cf-visitor": value }));
        expect(res.status).toBe(200);
      }
    });
  });
});
