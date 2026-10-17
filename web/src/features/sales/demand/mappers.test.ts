import { describe, expect, it } from "vitest";
import {
  demandSummary,
  groupByPlace,
  isShort,
  type Demand,
  type DemandRow,
  type DemandTotal,
} from "./mappers";

const place = (id: string, name = id) => ({ id, code: id.toUpperCase(), name });
const product = (id: string) => ({ id, code: id.toUpperCase(), name: `Product ${id}` });
const uom = { id: "u", code: "L", name: "Litre" };
const row = (location: string, productId: string, shortfall: string): DemandRow => ({
  location: place(location),
  product: product(productId),
  baseUom: uom,
  subscription: "0.0000",
  drafted: "0.0000",
  committed: "0.0000",
  needsStock: "10.0000",
  available: "5.0000",
  shortfall,
});
const total = (productId: string, shortfall: string): DemandTotal => ({
  product: product(productId),
  baseUom: uom,
  subscription: "0.0000",
  drafted: "0.0000",
  committed: "0.0000",
  needsStock: "10.0000",
  shortfall,
});

describe("isShort", () => {
  it("is short only when the shortfall is above nothing — exactly, whatever the scale or the digits", () => {
    expect(isShort({ shortfall: "0.0000" })).toBe(false);
    expect(isShort({ shortfall: "0" })).toBe(false);
    expect(isShort({ shortfall: "0.000001" })).toBe(true);
    expect(isShort({ shortfall: "120.0000" })).toBe(true);
    expect(isShort({ shortfall: "9007199254740993.0000" })).toBe(true); // beyond what a double holds
  });
});

describe("groupByPlace", () => {
  it("keeps the backend's order and counts the short products of each place", () => {
    const places = groupByPlace([
      row("gul", "milk", "3.0000"),
      row("gul", "ghee", "0.0000"),
      row("ctg", "milk", "0.0000"),
      row("gul", "salt", "1.0000"),
    ]);
    expect(places.map((p) => [p.location.id, p.rows.length, p.shortCount])).toEqual([
      ["gul", 3, 2],
      ["ctg", 1, 0],
    ]);
  });

  it("no rows, no places", () => {
    expect(groupByPlace([])).toEqual([]);
  });
});

describe("demandSummary", () => {
  it("counts the products, the places and the products short in total", () => {
    const demand: Pick<Demand, "rows" | "totals"> = {
      rows: [row("gul", "milk", "3.0000"), row("ctg", "milk", "0.0000"), row("ctg", "ghee", "0.0000")],
      totals: [total("milk", "3.0000"), total("ghee", "0.0000")],
    };
    expect(demandSummary(demand)).toEqual({ products: 2, places: 2, shortProducts: 1 });
  });
});
