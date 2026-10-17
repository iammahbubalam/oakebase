import { describe, expect, it } from "vitest";
import { RESERVATION_FILTERS } from "./schemas";
import { RESERVATION_STATUS, toReservationRow, type StockReservationListView } from "./mappers";
import { parseSearchParams } from "@/lib/url/search-params";

const view: StockReservationListView = {
  id: "r-1",
  locationId: "w-1",
  location: { id: "w-1", code: "W-1", name: "Main warehouse" },
  productId: "p-1",
  batchId: null,
  quantity: "10.000000",
  quantityConsumed: "4.000000",
  remaining: "6.000000",
  sourceDocType: "SALES_ORDER",
  sourceDocId: "so-1",
  sourceDocLineId: "sol-1",
  status: "ACTIVE",
  expiresAt: "2026-11-01T00:00:00Z",
  version: 2,
};

describe("reservations", () => {
  it("maps what the list shows and nothing else", () => {
    expect(toReservationRow(view)).toEqual({
      id: "r-1",
      productId: "p-1",
      batchId: null,
      quantity: "10.000000",
      quantityConsumed: "4.000000",
      remaining: "6.000000",
      sourceDocType: "SALES_ORDER",
      sourceDocId: "so-1",
      status: "ACTIVE",
      expiresAt: "2026-11-01T00:00:00Z",
    });
  });

  it("has a label for every status the backend has", () => {
    for (const status of ["ACTIVE", "CONSUMED", "RELEASED", "EXPIRED"] as const) {
      expect(RESERVATION_STATUS[status].label).toBeTruthy();
    }
  });

  it("URL filters: valid ones are kept, garbage reads as unfiltered", () => {
    const id = "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d";
    expect(
      parseSearchParams(RESERVATION_FILTERS, { locationId: id, productId: id, status: "ACTIVE" }),
    ).toEqual({
      locationId: id,
      productId: id,
      status: "ACTIVE",
    });
    expect(
      parseSearchParams(RESERVATION_FILTERS, { locationId: "x", productId: "y", status: "NOPE" }),
    ).toEqual({
      locationId: undefined,
      productId: undefined,
      status: undefined,
    });
  });
});
