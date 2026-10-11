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
    await expect(refreshOnce("dead", "dev")).resolves.toEqual({ ok: false, reason: "rejected" });
  });

  it("sends the device id the backend binds the session to", async () => {
    const fetchMock = vi.fn<typeof fetch>(
      async () => new Response(JSON.stringify({ accessToken: "a", refreshToken: "r" }), { status: 200 }),
    );
    vi.stubGlobal("fetch", fetchMock);
    const { refreshOnce } = await import("./backend-auth");
    await refreshOnce("r-dev", "device-42");
    const [url, init] = fetchMock.mock.calls[0] ?? [];
    expect(url).toBe("http://api.test/api/v1/auth/refresh");
    expect(new Headers(init?.headers).get("X-Device-Id")).toBe("device-42");
  });

  it("tells a refused refresh token apart from a backend that did not answer", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => new Response("{}", { status: 401 })),
    );
    const { refreshOnce } = await import("./backend-auth");
    expect(await refreshOnce("r-401", "d")).toEqual({ ok: false, reason: "rejected" });

    vi.stubGlobal(
      "fetch",
      vi.fn(async () => new Response("{}", { status: 503 })),
    );
    expect(await refreshOnce("r-503", "d")).toEqual({ ok: false, reason: "unavailable" });

    vi.stubGlobal(
      "fetch",
      vi.fn(async () => {
        throw new TypeError("fetch failed");
      }),
    );
    expect(await refreshOnce("r-down", "d")).toEqual({ ok: false, reason: "unavailable" });
  });

  it("a rate-limited (429) or timed-out (408) refresh does not end the session: an office behind one IP shares the limit", async () => {
    const { refreshOnce } = await import("./backend-auth");
    for (const status of [429, 408]) {
      vi.stubGlobal(
        "fetch",
        vi.fn(async () => new Response("{}", { status })),
      );
      expect(await refreshOnce(`r-${status}`, "d")).toEqual({ ok: false, reason: "unavailable" });
    }
  });

  it("does not remember an unavailable backend: the next request tries again", async () => {
    const fetchMock = vi.fn(async () => new Response("{}", { status: 503 }));
    vi.stubGlobal("fetch", fetchMock);
    const { refreshOnce } = await import("./backend-auth");
    await refreshOnce("r-x", "d");
    await refreshOnce("r-x", "d");
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("remembers a real answer briefly, so a request still carrying the old token reuses it", async () => {
    const fetchMock = vi.fn(
      async () => new Response(JSON.stringify({ accessToken: "a", refreshToken: "r" }), { status: 200 }),
    );
    vi.stubGlobal("fetch", fetchMock);
    const { refreshOnce } = await import("./backend-auth");
    await refreshOnce("r-y", "d");
    await refreshOnce("r-y", "d");
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("answers 502 instead of crashing when Spring is down at sign-in", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => {
        throw new TypeError("fetch failed");
      }),
    );
    const { login } = await import("./backend-auth");
    expect(await login("admin", "pw", "d", {})).toMatchObject({
      ok: false,
      status: 502,
      body: { code: "WEB.UNREACHABLE" },
    });
  });
});
