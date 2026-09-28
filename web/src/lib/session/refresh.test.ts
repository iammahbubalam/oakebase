import { describe, expect, it, vi } from "vitest";
import type { refreshOnce } from "./backend-auth";
import { ensureFreshSession } from "./refresh";

const now = 1_800_000_000_000;
const jwt = (expMs: number) =>
  ["e30", Buffer.from(JSON.stringify({ exp: expMs / 1000 })).toString("base64url"), "s"].join(".");
const tokens = { accessToken: "a2", refreshToken: "r2" };

describe("ensureFreshSession", () => {
  it("nobody signed in → none, no call", async () => {
    const refresh = vi.fn<typeof refreshOnce>();
    expect(await ensureFreshSession({}, now, refresh)).toEqual({ kind: "none" });
    expect(refresh).not.toHaveBeenCalled();
  });

  it("a token good for minutes → fresh, no call", async () => {
    const refresh = vi.fn<typeof refreshOnce>();
    const state = await ensureFreshSession(
      { accessToken: jwt(now + 10 * 60_000), refreshToken: "r1" },
      now,
      refresh,
    );
    expect(state).toEqual({ kind: "fresh" });
    expect(refresh).not.toHaveBeenCalled();
  });

  it("missing or nearly expired → one refresh with the device id → rotated", async () => {
    const refresh = vi.fn<typeof refreshOnce>(async () => ({ ok: true, tokens }));
    expect(await ensureFreshSession({ refreshToken: "r1", deviceId: "d1" }, now, refresh)).toEqual({
      kind: "rotated",
      tokens,
    });
    expect(
      await ensureFreshSession(
        { accessToken: jwt(now + 30_000), refreshToken: "r1", deviceId: "d1" },
        now,
        refresh,
      ),
    ).toMatchObject({ kind: "rotated" });
    expect(refresh).toHaveBeenCalledWith("r1", "d1", undefined);
  });

  it("the backend refused the refresh token → lost (sign out)", async () => {
    const refresh = vi.fn<typeof refreshOnce>(async () => ({ ok: false, reason: "rejected" }));
    expect(await ensureFreshSession({ refreshToken: "r1" }, now, refresh)).toEqual({ kind: "lost" });
  });

  it("the backend did not answer → unavailable (keep the session)", async () => {
    const refresh = vi.fn<typeof refreshOnce>(async () => ({ ok: false, reason: "unavailable" }));
    expect(await ensureFreshSession({ refreshToken: "r1" }, now, refresh)).toEqual({ kind: "unavailable" });
  });
});
