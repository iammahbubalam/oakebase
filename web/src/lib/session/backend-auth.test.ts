import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

describe("refreshOnce", () => {
  beforeEach(() => {
    vi.stubEnv("OAKEBASE_API_URL", "http://api.test");
    vi.resetModules();
  });
  afterEach(() => {
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
  });

  it("sends one refresh for many concurrent callers holding the same token", async () => {
    // The backend treats a reused refresh token as theft and revokes the whole session, so two
    // requests racing an expired access token must share one refresh.
    const fetchMock = vi.fn(
      async () =>
        new Response(JSON.stringify({ accessToken: "a2", refreshToken: "r2", tokenType: "Bearer" }), {
          status: 200,
        }),
    );
    vi.stubGlobal("fetch", fetchMock);
    const { refreshOnce } = await import("./backend-auth");

    const results = await Promise.all([1, 2, 3, 4, 5].map(() => refreshOnce("r1", "dev")));

    expect(fetchMock).toHaveBeenCalledTimes(1);
    for (const r of results)
      expect(r).toEqual({ ok: true, tokens: { accessToken: "a2", refreshToken: "r2" } });
  });

  it("reports a failed refresh without throwing", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => new Response("{}", { status: 401 })),
    );
    const { refreshOnce } = await import("./backend-auth");
    await expect(refreshOnce("dead", "dev")).resolves.toEqual({ ok: false });
  });

  it("sends the device id the backend binds the session to", async () => {
    const fetchMock = vi.fn<typeof fetch>(
      async () => new Response(JSON.stringify({ accessToken: "a", refreshToken: "r" }), { status: 200 }),
    );
    vi.stubGlobal("fetch", fetchMock);
    const { refreshOnce } = await import("./backend-auth");
    await refreshOnce("r-dev", "device-42");
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe("http://api.test/api/v1/auth/refresh");
    expect(new Headers(init?.headers).get("X-Device-Id")).toBe("device-42");
  });
});
