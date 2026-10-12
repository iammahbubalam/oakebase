import { describe, expect, it } from "vitest";
import { timezoneOptions } from "./timezones";

describe("timezoneOptions", () => {
  it("lists real zones and keeps the current one even when it is not listed", () => {
    expect(timezoneOptions().length).toBeGreaterThan(100);
    expect(timezoneOptions("Asia/Dhaka")).toContain("Asia/Dhaka");
    expect(timezoneOptions("Mars/Olympus")[0]).toBe("Mars/Olympus");
  });
});
