import { describe, expect, it } from "vitest";
import { closedCount, nextYearStart, sortYears, type FiscalYear } from "./mappers";

const period = (no: number, status: "OPEN" | "CLOSED" = "OPEN") =>
  ({ id: `p${no}`, periodNo: no, status }) as FiscalYear["periods"][number];
const year = (
  label: string,
  startsOn: string,
  endsOn: string,
  periods = [period(2), period(1)],
): FiscalYear => ({ id: label, label, startsOn, endsOn, status: "OPEN", periods }) as FiscalYear;

describe("fiscal years", () => {
  it("newest year first, each year's periods in order", () => {
    const sorted = sortYears([
      year("FY25", "2025-07-01", "2026-06-30"),
      year("FY26", "2026-07-01", "2027-06-30"),
    ]);
    expect(sorted.map((y) => y.label)).toEqual(["FY26", "FY25"]);
    expect(sorted[0]!.periods.map((p) => p.periodNo)).toEqual([1, 2]);
  });

  it("a new year starts the day after the latest ends, across month and year ends", () => {
    expect(nextYearStart([year("A", "2025-07-01", "2026-06-30")])).toBe("2026-07-01");
    expect(
      nextYearStart([year("A", "2025-01-01", "2025-12-31"), year("B", "2024-01-01", "2024-12-31")]),
    ).toBe("2026-01-01");
    expect(nextYearStart([year("A", "2027-02-01", "2028-02-29")])).toBe("2028-03-01"); // leap day
  });

  it("with no year there is nothing to follow", () => {
    expect(nextYearStart([])).toBeNull();
  });

  it("counts the closed periods", () => {
    expect(closedCount({ periods: [period(1, "CLOSED"), period(2), period(3, "CLOSED")] })).toBe(2);
  });
});
