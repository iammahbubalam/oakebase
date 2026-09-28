import { NextRequest } from "next/server";
import { afterEach, describe, expect, it, vi } from "vitest";

const ensureFreshSession = vi.fn();
vi.mock("@/lib/session/refresh", () => ({
  ensureFreshSession: (...args: unknown[]) => ensureFreshSession(...args),
}));

const { proxy } = await import("./proxy");

const request = (path: string, cookie = "") =>
  new NextRequest(`http://localhost:3000${path}`, { headers: cookie ? { cookie } : {} });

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
});
