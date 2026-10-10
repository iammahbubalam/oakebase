import { describe, expect, it } from "vitest";
import { formatDate, formatDateTime, fromLocalInput, todayDateString, toLocalInput } from "./datetime";
import { addDecimals, compareDecimals, formatDecimal, lineTotal, MONEY_SCALE, parseDecimal } from "./decimal";
import { formatAmount, formatMoney } from "./money";
import { formatQuantity } from "./quantity";

describe("decimal", () => {
  it("parses and prints at the backend's scale", () => {
    expect(parseDecimal("12.5", MONEY_SCALE)).toBe(125000n);
    expect(formatDecimal(125000n, MONEY_SCALE)).toBe("12.5000");
    expect(formatDecimal(-5n, MONEY_SCALE)).toBe("-0.0005");
  });

  it("refuses what is not a decimal, or has more decimals than the scale allows", () => {
    expect(() => parseDecimal("1e3", 4)).toThrow();
    expect(() => parseDecimal("1.23456", 4)).toThrow();
    expect(parseDecimal("1.23450", 4)).toBe(12345n); // trailing zeros are fine
  });

  it("quantity × price = money, rounded half-up", () => {
    expect(lineTotal("2.500000", "70.0000")).toBe("175.0000");
    expect(lineTotal("0.333333", "0.0100")).toBe("0.0033");
    expect(lineTotal("0.000050", "1.0000")).toBe("0.0001"); // exactly half → up
    expect(lineTotal("0.000049", "1.0000")).toBe("0.0000");
  });

  it("adds exactly where floating point would not", () => {
    expect(addDecimals("0.1000", "0.2000", 4)).toBe("0.3000");
    expect(compareDecimals("999999999999999.9999", "999999999999999.9998", 4)).toBe(1);
  });
});

describe("money", () => {
  it("formats with the taka sign and lakh/crore grouping", () => {
    expect(formatMoney("123456.5000", "BDT")).toBe("৳1,23,456.50");
    expect(formatMoney("-1234.5", "BDT")).toBe("-৳1,234.50");
  });

  it("formats the exact string — no float rounding on huge amounts", () => {
    // As a float this would be 1000000000000000 and print 1,00,00,00,00,00,00,000.00.
    expect(formatAmount("999999999999999.9949")).toBe("99,99,99,99,99,99,999.99");
  });

  it("shows no symbol when the currency is unknown", () => {
    expect(formatMoney("75.5", null)).toBe("75.50");
  });
});

describe("quantity", () => {
  it("drops trailing zeros and adds the unit", () => {
    expect(formatQuantity("2.500000", "kg")).toBe("2.5 kg");
    expect(formatQuantity("125000.000000", "PCS")).toBe("1,25,000 PCS");
    expect(formatQuantity("0.000001")).toBe("0.000001");
  });
});

describe("datetime", () => {
  it("shows an instant in the organization's timezone", () => {
    expect(formatDateTime("2026-09-27T18:30:00Z", "Asia/Dhaka")).toBe("28 Sep 2026, 00:30");
    expect(formatDate("2026-09-27T18:30:00Z", "Asia/Dhaka")).toBe("28 Sep 2026");
  });

  it("says UTC when the timezone is unknown", () => {
    expect(formatDateTime("2026-09-27T18:30:00Z", null)).toBe("27 Sep 2026, 18:30 UTC");
  });

  it("round-trips a date-time input in the organization's timezone", () => {
    expect(fromLocalInput("2026-09-28T00:30", "Asia/Dhaka")).toBe("2026-09-27T18:30:00.000Z");
    expect(toLocalInput("2026-09-27T18:30:00Z", "Asia/Dhaka")).toBe("2026-09-28T00:30");
  });

  it("handles a zone with daylight saving", () => {
    expect(fromLocalInput("2026-07-01T12:00", "Europe/London")).toBe("2026-07-01T11:00:00.000Z");
    expect(fromLocalInput("2026-01-01T12:00", "Europe/London")).toBe("2026-01-01T12:00:00.000Z");
  });

  it("formats today's date in the organization's timezone", () => {
    const fixed = new Date("2026-09-27T22:30:00Z");
    expect(todayDateString("Asia/Dhaka", fixed)).toBe("2026-09-28");
    expect(todayDateString("UTC", fixed)).toBe("2026-09-27");
  });
});
