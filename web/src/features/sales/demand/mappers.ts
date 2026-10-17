import { QUANTITY_SCALE, compareDecimals } from "@/domain/decimal";
import type { components } from "@/generated/schema";

/** What the backend answers for a day: per place and product, and in total per product (all quantities in the product's base unit). */
export type Demand = components["schemas"]["DemandResponse"];
export type DemandRow = Demand["rows"][number];
export type DemandTotal = Demand["totals"][number];

/** A figure with a `shortfall` (a row or a total) is short when the shortfall is above nothing. Exact: no `Number`. */
export function isShort(figure: { shortfall: string }): boolean {
  return compareDecimals(figure.shortfall, "0", QUANTITY_SCALE) > 0;
}

export type PlaceDemand = { location: DemandRow["location"]; rows: DemandRow[]; shortCount: number };

/** The rows by place, in the order the backend sent them (by place, then product code). */
export function groupByPlace(rows: readonly DemandRow[]): PlaceDemand[] {
  const places = new Map<string, PlaceDemand>();
  for (const row of rows) {
    const place = places.get(row.location.id) ?? { location: row.location, rows: [], shortCount: 0 };
    place.rows.push(row);
    if (isShort(row)) place.shortCount += 1;
    places.set(row.location.id, place);
  }
  return [...places.values()];
}

/** The line above the tables: how much there is to look at, and how much of it is short. */
export function demandSummary(demand: Pick<Demand, "rows" | "totals">): {
  products: number;
  places: number;
  shortProducts: number;
} {
  return {
    products: demand.totals.length,
    places: new Set(demand.rows.map((row) => row.location.id)).size,
    shortProducts: demand.totals.filter(isShort).length,
  };
}
