import { describe, expect, it } from "vitest";
import { endOfDayInstant, isCalendarDate, startOfDayInstant } from "./datetime";

describe("isCalendarDate", () => {
  it("accepts real dates, including 29 Feb of a leap year", () => {
    expect(isCalendarDate("2026-10-01")).toBe(true);
    expect(isCalendarDate("2028-02-29")).toBe(true);
  });

  it("rejects what the date input never produces and what a typed URL might", () => {
    for (const bad of [
      "2026-02-30",
      "2027-02-29",
      "2026-13-01",
      "2026-00-10",
      "2026-1-1",
      "01/10/2026",
      "",
      "garbage",
      "2026-10-01T00:00",
    ]) {
      expect(isCalendarDate(bad), bad).toBe(false);
    }
  });
});

describe("day boundaries in the organization's timezone", () => {
  it("Dhaka (UTC+6): the day starts six hours before UTC midnight and ends 1 ms before the next one", () => {
    expect(startOfDayInstant("2026-10-01", "Asia/Dhaka")).toBe("2026-09-30T18:00:00.000Z");
    expect(endOfDayInstant("2026-10-01", "Asia/Dhaka")).toBe("2026-10-01T17:59:59.999Z");
  });

  it("an unknown timezone reads as UTC, like the display", () => {
    expect(startOfDayInstant("2026-10-01", null)).toBe("2026-10-01T00:00:00.000Z");
    expect(endOfDayInstant("2026-10-01", null)).toBe("2026-10-01T23:59:59.999Z");
  });

  it("end of day crosses month and year ends", () => {
    expect(endOfDayInstant("2026-12-31", null)).toBe("2026-12-31T23:59:59.999Z");
    expect(endOfDayInstant("2028-02-29", null)).toBe("2028-02-29T23:59:59.999Z");
  });

  it("a daylight-saving day is 23 or 25 hours long, not 24 (New York)", () => {
    // Spring forward: 8 Mar 2026 has 23 hours. Fall back: 1 Nov 2026 has 25.
    const hours = (day: string) =>
      (Date.parse(endOfDayInstant(day, "America/New_York")) +
        1 -
        Date.parse(startOfDayInstant(day, "America/New_York"))) /
      3_600_000;
    expect(hours("2026-03-08")).toBe(23);
    expect(hours("2026-11-01")).toBe(25);
    expect(hours("2026-06-15")).toBe(24);
  });

  it("refuses a value that is not a calendar date instead of guessing", () => {
    expect(() => startOfDayInstant("2026-02-30", "Asia/Dhaka")).toThrow(RangeError);
    expect(() => endOfDayInstant("nope", null)).toThrow(RangeError);
  });
});

describe("formatCalendarDate", () => {
  it("writes a day the way people read it, with no time zone involved", async () => {
    const { formatCalendarDate } = await import("./datetime");
    expect(formatCalendarDate("2026-10-10")).toBe("10 Oct 2026");
    expect(formatCalendarDate("2026-01-05")).toBe("5 Jan 2026");
  });

  it("returns anything that is not a real day unchanged", async () => {
    const { formatCalendarDate } = await import("./datetime");
    expect(formatCalendarDate("2026-02-30")).toBe("2026-02-30");
    expect(formatCalendarDate("soon")).toBe("soon");
  });
});

describe("addDays", () => {
  it("moves a calendar day across month and year ends, and back", async () => {
    const { addDays } = await import("./datetime");
    expect(addDays("2026-10-17", 1)).toBe("2026-10-18");
    expect(addDays("2026-10-31", 1)).toBe("2026-11-01");
    expect(addDays("2026-12-31", 1)).toBe("2027-01-01");
    expect(addDays("2024-02-28", 1)).toBe("2024-02-29");
    expect(addDays("2026-03-01", -1)).toBe("2026-02-28");
    expect(addDays("2026-10-17", 0)).toBe("2026-10-17");
  });

  it("refuses what is not a real day", async () => {
    const { addDays } = await import("./datetime");
    expect(() => addDays("2026-02-30", 1)).toThrow(RangeError);
  });
});
