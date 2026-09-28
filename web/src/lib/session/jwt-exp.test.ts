import { describe, expect, it } from "vitest";
import { expiresAt, needsRefresh, REFRESH_LEEWAY_MS } from "./jwt-exp";

const jwt = (payload: object) =>
  ["e30", Buffer.from(JSON.stringify(payload)).toString("base64url"), "sig"].join(".");

describe("jwt exp", () => {
  const exp = 1_900_000_000; // seconds
  const token = jwt({ sub: "u", exp });

  it("reads exp (seconds) as epoch milliseconds", () => {
    expect(expiresAt(token)).toBe(exp * 1000);
  });

  it("returns undefined for anything that is not a readable JWT", () => {
    expect(expiresAt(undefined)).toBeUndefined();
    expect(expiresAt("garbage")).toBeUndefined();
    expect(expiresAt("a.!!!.c")).toBeUndefined();
    expect(expiresAt(jwt({ sub: "u" }))).toBeUndefined();
  });

  it("refreshes when missing, unreadable, or inside the last minute", () => {
    expect(needsRefresh(undefined)).toBe(true);
    expect(needsRefresh("garbage")).toBe(true);
    expect(needsRefresh(token, exp * 1000 - REFRESH_LEEWAY_MS - 1)).toBe(false);
    expect(needsRefresh(token, exp * 1000 - REFRESH_LEEWAY_MS + 1)).toBe(true);
    expect(needsRefresh(token, exp * 1000 + 1)).toBe(true);
  });
});
