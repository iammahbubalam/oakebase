import { describe, expect, it } from "vitest";
import { MONEY_SCALE, sumDecimals } from "./decimal";
import { nowLocalInput, todayDateString } from "./datetime";

describe("nowLocalInput — the default of every business-time input", () => {
  // 07:36 UTC on 10 Oct 2026 is 13:36 in Dhaka (UTC+6, no daylight saving).
  const instant = new Date("2026-10-10T07:36:20Z");

  it("is the organization's wall clock, not UTC (the 2026-10-10 audit measured 07:36 shown for 13:36)", () => {
    expect(nowLocalInput("Asia/Dhaka", instant)).toBe("2026-10-10T13:36");
  });

  it("without a known timezone it is UTC", () => {
    expect(nowLocalInput(null, instant)).toBe("2026-10-10T07:36");
  });

  it("crosses midnight correctly: 20:00 UTC is already tomorrow in Dhaka", () => {
    const late = new Date("2026-10-10T20:00:00Z");
    expect(nowLocalInput("Asia/Dhaka", late)).toBe("2026-10-11T02:00");
    expect(todayDateString("Asia/Dhaka", late)).toBe("2026-10-11");
    expect(todayDateString(null, late)).toBe("2026-10-10");
  });
});

describe("sumDecimals", () => {
  it("is exact where floating point is not", () => {
    expect(0.1 + 0.2).not.toBe(0.3); // the reason this exists
    expect(sumDecimals(["0.1000", "0.2000"], MONEY_SCALE)).toBe("0.3000");
    expect(sumDecimals(["1234567890123.4567", "0.0001"], MONEY_SCALE)).toBe("1234567890123.4568");
  });

  it("an empty list is zero; negatives subtract", () => {
    expect(sumDecimals([], MONEY_SCALE)).toBe("0.0000");
    expect(sumDecimals(["5.0000", "-7.2500"], MONEY_SCALE)).toBe("-2.2500");
  });
});

import { trimDecimal } from "./decimal";

describe("trimDecimal", () => {
  it.each([
    ["10.500000", "10.5"],
    ["2.000000", "2"],
    ["0.000100", "0.0001"],
    ["7", "7"],
    ["100.000000", "100"],
  ])("%s → %s", (input, expected) => {
    expect(trimDecimal(input)).toBe(expected);
  });
});
