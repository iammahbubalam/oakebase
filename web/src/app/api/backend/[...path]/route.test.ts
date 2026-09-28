import { NextRequest } from "next/server";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { GET, POST } from "./route";

const ctx = (...path: string[]) => ({ params: Promise.resolve({ path }) });
const request = (method: string, url: string, headers: Record<string, string> = {}, body?: string) =>
  new NextRequest(`http://localhost:3000${url}`, {
    method,
    headers: { host: "localhost:3000", ...headers },
    body,
  });

describe("/api/backend proxy route", () => {
  let fetchMock: ReturnType<typeof vi.fn<typeof fetch>>;

  beforeEach(() => {
    vi.stubEnv("OAKEBASE_API_URL", "http://spring.test");
    fetchMock = vi.fn<typeof fetch>(
      async () =>
        new Response('{"id":"u1"}', {
          status: 200,
          headers: {
            "content-type": "application/json",
            "x-correlation-id": "c-from-spring",
            "set-cookie": "x=1",
          },
        }),
    );
    vi.stubGlobal("fetch", fetchMock);
    vi.spyOn(console, "error").mockImplementation(() => undefined);
  });
  afterEach(() => {
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it("refuses the auth endpoints with a 404, without calling Spring", async () => {
    const res = await GET(
      request("GET", "/api/backend/api/v1/auth/refresh"),
      ctx("api", "v1", "auth", "refresh"),
    );
    expect(res.status).toBe(404);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("adds the token and a correlation id, and returns Spring's correlation id to the browser", async () => {
    const res = await GET(
      request("GET", "/api/backend/api/v1/me", { cookie: "oke_at=tok" }),
      ctx("api", "v1", "me"),
    );
    const [url, init] = fetchMock.mock.calls[0] ?? [];
    expect(url).toBe("http://spring.test/api/v1/me");
    const sent = new Headers(init?.headers);
    expect(sent.get("authorization")).toBe("Bearer tok");
    expect(sent.get("x-correlation-id")).toMatch(/^[0-9a-f-]{36}$/);
    expect(res.headers.get("x-correlation-id")).toBe("c-from-spring");
    expect(res.headers.has("set-cookie")).toBe(false); // Spring's headers are allowlisted, not copied
    expect(init?.signal).toBeInstanceOf(AbortSignal);
  });

  it("passes the caller's address on, so rate limits and audit rows are per user (ADR-033)", async () => {
    await GET(
      request("GET", "/api/backend/api/v1/me", { "x-forwarded-for": "203.0.113.9" }),
      ctx("api", "v1", "me"),
    );
    expect(new Headers(fetchMock.mock.calls[0]?.[1]?.headers).get("x-forwarded-for")).toBe("203.0.113.9");
  });

  it("sends a POST without an Idempotency-Key exactly as it came — no invented key", async () => {
    const req = request(
      "POST",
      "/api/backend/api/v1/sales-orders",
      { origin: "http://localhost:3000", "content-type": "application/json" },
      "{}",
    );
    await POST(req, ctx("api", "v1", "sales-orders"));
    expect(new Headers(fetchMock.mock.calls[0]?.[1]?.headers).has("idempotency-key")).toBe(false);
  });

  it("forwards the client's key unchanged", async () => {
    const req = request(
      "POST",
      "/api/backend/api/v1/sales-orders",
      { origin: "http://localhost:3000", "idempotency-key": "intent-1" },
      "{}",
    );
    await POST(req, ctx("api", "v1", "sales-orders"));
    expect(new Headers(fetchMock.mock.calls[0]?.[1]?.headers).get("idempotency-key")).toBe("intent-1");
  });

  it("refuses a cross-origin write", async () => {
    const req = request("POST", "/api/backend/api/v1/products", { origin: "https://evil.example" }, "{}");
    expect((await POST(req, ctx("api", "v1", "products"))).status).toBe(403);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("clears the session cookies when Spring says 401", async () => {
    fetchMock.mockResolvedValueOnce(new Response('{"code":"COMMON.UNAUTHENTICATED"}', { status: 401 }));
    const res = await GET(request("GET", "/api/backend/api/v1/me"), ctx("api", "v1", "me"));
    expect(res.status).toBe(401);
    expect(res.cookies.get("oke_at")?.value).toBe("");
    expect(res.cookies.get("oke_rt")?.value).toBe("");
  });

  it("answers 502 WEB.UNREACHABLE when Spring is down", async () => {
    fetchMock.mockRejectedValueOnce(new TypeError("fetch failed"));
    const res = await GET(request("GET", "/api/backend/api/v1/me"), ctx("api", "v1", "me"));
    expect(res.status).toBe(502);
    expect(await res.json()).toMatchObject({ code: "WEB.UNREACHABLE" });
    expect(res.headers.get("x-correlation-id")).toMatch(/^[0-9a-f-]{36}$/);
  });

  it("answers 504 WEB.TIMEOUT when Spring does not answer in time", async () => {
    fetchMock.mockRejectedValueOnce(new DOMException("timed out", "TimeoutError"));
    const res = await GET(request("GET", "/api/backend/api/v1/me"), ctx("api", "v1", "me"));
    expect(res.status).toBe(504);
    expect(await res.json()).toMatchObject({ code: "WEB.TIMEOUT" });
  });
});
