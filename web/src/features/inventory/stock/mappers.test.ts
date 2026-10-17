import { describe, expect, it } from "vitest";
import { toStockBalanceRow, type StockBalanceListView } from "./mappers";

const sampleBalanceView: StockBalanceListView = {
  locationId: "wh-1",
  location: { id: "wh-1", code: "WH-1", name: "Main warehouse" },
  productId: "p-1",
  productCode: "MILK-500",
  productName: "Whole Milk 500ml",
  baseUomId: "u-base",
  baseUomCode: "kg",
  batchId: "b-1",
  quantityOnHand: "100.000000",
  quantityReserved: "15.500000",
  avgUnitCost: "45.0000",
  totalValue: "4500.0000",
  version: 1,
};

describe("stock mappers", () => {
  it("maps StockBalanceListView to StockBalanceRow with decimal availableQty", () => {
    const row = toStockBalanceRow(sampleBalanceView);
    expect(row).toEqual({
      locationId: "wh-1",
      productId: "p-1",
      productCode: "MILK-500",
      productName: "Whole Milk 500ml",
      baseUomCode: "kg",
      batchId: "b-1",
      batchNo: null,
      quantityOnHand: "100.000000",
      quantityReserved: "15.500000",
      availableQty: "84.500000",
      unitCost: "45.0000",
      totalValue: "4500.0000",
    });
  });

  it("handles zero reserved quantity", () => {
    const row = toStockBalanceRow({
      ...sampleBalanceView,
      quantityOnHand: "50.000000",
      quantityReserved: "0.000000",
    });
    expect(row.availableQty).toBe("50.000000");
  });
});
