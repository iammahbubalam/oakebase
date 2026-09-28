import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("@/lib/session/access-token", () => ({
  readAccessToken: async () => "token-1",
  readClientContext: async () => ({ forwardedFor: "203.0.113.9", userAgent: "Firefox" }),
}));

const json = (status: number, body: unknown, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json", ...headers } });

describe("serverApi", () => {
  beforeEach(() => {
    vi.stubEnv("OAKEBASE_API_URL", "http://spring.test/");
    vi.spyOn(console, "error").mockImplementation(() => undefined);
  });
  afterEach(() => {
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  async function load(fetchMock: typeof fetch) {
    vi.stubGlobal("fetch", fetchMock);
    return import("./server");
  }

  it("calls Spring directly with the token, a correlation id, no-store and a timeout", async () => {
    const fetchMock = vi.fn<typeof fetch>(async () => json(200, { id: "u1" }));
    const { serverApi, unwrap } = await load(fetchMock);

    const me = await unwrap(serverApi.GET("/api/v1/me"));

    expect(me).toEqual({ id: "u1" });
    const [url, init] = fetchMock.mock.calls[0] ?? [];
    expect(url).toBe("http://spring.test/api/v1/me");
    const headers = new Headers(init?.headers);
    expect(headers.get("Authorization")).toBe("Bearer token-1");
    expect(headers.get("X-Forwarded-For")).toBe("203.0.113.9"); // the user's address, not ours (ADR-033)
    expect(headers.get("X-Correlation-Id")).toMatch(/^[0-9a-f-]{36}$/);
    expect(init?.cache).toBe("no-store");
    expect(init?.signal).toBeInstanceOf(AbortSignal);
  });

  it("keeps the query string", async () => {
    const fetchMock = vi.fn<typeof fetch>(async () => json(200, { items: [], nextCursor: null }));
    const { serverApi, unwrap } = await load(fetchMock);
    await unwrap(
      serverApi.GET("/api/v1/products", { params: { query: { organizationId: "o1", limit: 5 } } }),
    );
    expect(fetchMock.mock.calls[0]?.[0]).toBe("http://spring.test/api/v1/products?organizationId=o1&limit=5");
  });

  it.each([
    [401, "COMMON.UNAUTHENTICATED", "unauthenticated"],
    [404, "CATALOG.PRODUCT_NOT_FOUND", "not_found"],
    [500, "COMMON.UNEXPECTED", "server"],
  ])("a %i becomes an ApiError with category %s", async (status, code, category) => {
    const { serverApi, unwrap } = await load(
      vi.fn<typeof fetch>(async () => json(status, { code, correlationId: "c-7" })),
    );
    await expect(unwrap(serverApi.GET("/api/v1/me"))).rejects.toMatchObject({
      status,
      code,
      category,
      correlationId: "c-7",
    });
  });

  it("a backend that does not answer fails as a network error carrying our correlation id", async () => {
    const { serverApi, unwrap } = await load(
      vi.fn<typeof fetch>(async () => {
        throw new DOMException("The operation was aborted due to timeout", "TimeoutError");
      }),
    );
    const error = await unwrap(serverApi.GET("/api/v1/me")).catch((e: unknown) => e);
    expect(error).toMatchObject({ category: "network", code: "WEB.TIMEOUT" });
    expect((error as { correlationId?: string }).correlationId).toMatch(/^[0-9a-f-]{36}$/);
    expect(console.error).toHaveBeenCalledWith(expect.stringContaining("GET /api/v1/me → no answer"));
  });

  it("really times out a hung backend", async () => {
    vi.useFakeTimers();
    const { BACKEND_TIMEOUT_MS } = await import("@/lib/config/server-env");
    // AbortSignal.timeout runs on a native timer; route it through the fake clock.
    vi.spyOn(AbortSignal, "timeout").mockImplementation((ms) => {
      const controller = new AbortController();
      setTimeout(() => controller.abort(new DOMException("timed out", "TimeoutError")), ms);
      return controller.signal;
    });
    const { serverApi, unwrap } = await load(
      vi.fn<typeof fetch>(
        (_url, init) =>
          new Promise((_resolve, reject) => {
            init?.signal?.addEventListener("abort", () => reject(init.signal?.reason));
          }),
      ),
    );
    const pending = unwrap(serverApi.GET("/api/v1/me")).catch((e: unknown) => e);
    await vi.advanceTimersByTimeAsync(BACKEND_TIMEOUT_MS + 1);
    expect(AbortSignal.timeout).toHaveBeenCalledWith(BACKEND_TIMEOUT_MS);
    expect(await pending).toMatchObject({ category: "network", code: "WEB.TIMEOUT" });
    vi.useRealTimers();
  });

  it("never logs the token", async () => {
    const { serverApi, unwrap } = await load(
      vi.fn<typeof fetch>(async () => json(500, { code: "COMMON.UNEXPECTED" })),
    );
    await unwrap(serverApi.GET("/api/v1/me")).catch(() => undefined);
    const logged = vi.mocked(console.error).mock.calls.flat().join(" ");
    expect(logged).toContain("500");
    expect(logged).not.toContain("token-1");
  });
});

describe("serverApi and Next.js control flow", () => {
  beforeEach(() => vi.stubEnv("OAKEBASE_API_URL", "http://spring.test"));
  afterEach(() => {
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
  });

  it("lets Next.js's own errors (dynamic rendering, redirects) through untouched", async () => {
    const signal = Object.assign(new Error("Dynamic server usage"), { digest: "DYNAMIC_SERVER_USAGE" });
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => {
        throw signal;
      }),
    );
    const { serverApi, unwrap } = await import("./server");
    await expect(unwrap(serverApi.GET("/api/v1/me"))).rejects.toBe(signal);
  });
});
