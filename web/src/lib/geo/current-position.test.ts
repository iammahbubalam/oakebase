import { afterEach, describe, expect, it, vi } from "vitest";
import { PositionError, currentPosition } from "./current-position";

type Success = (p: { coords: { latitude: number; longitude: number; accuracy: number } }) => void;
type Failure = (e: { code: number; PERMISSION_DENIED: 1; POSITION_UNAVAILABLE: 2; TIMEOUT: 3 }) => void;

function stub(geolocation: unknown, secure = true) {
  vi.stubGlobal("navigator", { geolocation });
  Object.defineProperty(window, "isSecureContext", { value: secure, configurable: true });
}
const failure = (code: 1 | 2 | 3) => ({
  code,
  PERMISSION_DENIED: 1 as const,
  POSITION_UNAVAILABLE: 2 as const,
  TIMEOUT: 3 as const,
});

afterEach(() => {
  vi.unstubAllGlobals();
  Object.defineProperty(window, "isSecureContext", { value: true, configurable: true });
});

describe("currentPosition", () => {
  it("answers six decimals and the accuracy in metres (one decimal, never above the server's bound)", async () => {
    stub({
      getCurrentPosition: (ok: Success) =>
        ok({ coords: { latitude: 23.78061234567, longitude: 90.4, accuracy: 8.26 } }),
    });
    await expect(currentPosition()).resolves.toEqual({
      latitude: "23.780612",
      longitude: "90.400000",
      accuracyMeters: "8.3",
    });
    stub({
      getCurrentPosition: (ok: Success) => ok({ coords: { latitude: 1, longitude: 2, accuracy: 5_000_000 } }),
    });
    expect((await currentPosition()).accuracyMeters).toBe("100000.0");
  });

  it("asks for a precise, fresh fix", async () => {
    const get = vi.fn<(ok: Success, fail: Failure, options: object) => void>((ok) =>
      ok({ coords: { latitude: 1, longitude: 2, accuracy: 3 } }),
    );
    stub({ getCurrentPosition: get });
    await currentPosition();
    expect(get.mock.calls[0]![2]).toMatchObject({ enableHighAccuracy: true, maximumAge: 0 });
  });

  it.each([
    [1, "DENIED"],
    [2, "UNAVAILABLE"],
    [3, "TIMEOUT"],
  ] as const)("a device error %i is %s, said in words", async (code, problem) => {
    stub({ getCurrentPosition: (_ok: Success, fail: Failure) => fail(failure(code)) });
    const error = await currentPosition().catch((e: unknown) => e);
    expect(error).toBeInstanceOf(PositionError);
    expect((error as PositionError).problem).toBe(problem);
    expect((error as PositionError).message).toMatch(/coordinates|Allow it/);
  });

  it("a browser without the API, or an insecure page, says so before asking", async () => {
    stub(undefined);
    expect(((await currentPosition().catch((e: unknown) => e)) as PositionError).problem).toBe("UNSUPPORTED");
    stub({ getCurrentPosition: vi.fn() }, false);
    expect(((await currentPosition().catch((e: unknown) => e)) as PositionError).problem).toBe("INSECURE");
  });
});
