import type { components } from "@/generated/schema";

export type FiscalYear = components["schemas"]["FiscalYearView"];
export type FiscalPeriod = FiscalYear["periods"][number];

/** Years newest first; each year's periods in order. (The backend creates 12 monthly periods with the year.) */
export function sortYears(years: readonly FiscalYear[]): FiscalYear[] {
  return [...years]
    .sort((a, b) => b.startsOn.localeCompare(a.startsOn))
    .map((year) => ({ ...year, periods: [...year.periods].sort((a, b) => a.periodNo - b.periodNo) }));
}

/** The start date a new year would take by default: the day after the latest year ends; `null` when there is none. */
export function nextYearStart(years: readonly FiscalYear[]): string | null {
  const latest = [...years].sort((a, b) => b.endsOn.localeCompare(a.endsOn))[0];
  if (!latest) return null;
  const [y, m, d] = latest.endsOn.split("-").map(Number) as [number, number, number];
  const next = new Date(Date.UTC(y, m - 1, d + 1));
  return `${next.getUTCFullYear()}-${String(next.getUTCMonth() + 1).padStart(2, "0")}-${String(next.getUTCDate()).padStart(2, "0")}`;
}

/** How many periods of a year are closed, for the summary line. */
export function closedCount(year: Pick<FiscalYear, "periods">): number {
  return year.periods.filter((p) => p.status === "CLOSED").length;
}
