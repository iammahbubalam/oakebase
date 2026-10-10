import { describe, expect, it } from "vitest";
import { directPurchaseTotal, type DirectPurchase } from "./direct/mappers";
import { supplierInvoiceLineAmounts, supplierInvoiceTotals, type SupplierInvoice } from "./invoices/mappers";
import {
  purchaseOrderLineTotal,
  purchaseOrderTotal,
  toPurchaseOrderRow,
  type PurchaseOrder,
} from "./orders/mappers";

type PoLine = PurchaseOrder["lines"][number];
type InvLine = SupplierInvoice["lines"][number];
type DpLine = DirectPurchase["lines"][number];

const poLine = (orderedQuantity: string, unitCost: string): PoLine =>
  ({ orderedQuantity, unitCost }) as unknown as PoLine;
const invLine = (quantity: string, unitCost: string, taxAmount: string, priceInclusive: boolean): InvLine =>
  ({ quantity, unitCost, taxAmount, priceInclusive }) as unknown as InvLine;
const dpLine = (quantity: string, unitCost: string): DpLine => ({ quantity, unitCost }) as unknown as DpLine;

describe("purchase order totals are exact decimal maths", () => {
  it("quantity × cost uses the backend's rounding, no float drift", () => {
    expect(purchaseOrderLineTotal(poLine("3.000000", "0.1000"))).toBe("0.3000"); // 3 × 0.1 is 0.30000000000000004 in floats
    expect(purchaseOrderLineTotal(poLine("0.333333", "0.0100"))).toBe("0.0033");
  });

  it("the total is the sum of the line totals, and zero for no lines", () => {
    const lines = [
      poLine("10.000000", "50.0000"),
      poLine("3.000000", "0.1000"),
      poLine("0.500000", "9.9999"),
    ];
    expect(purchaseOrderTotal(lines)).toBe("505.3000"); // 500 + 0.3 + 5.0000 (4.99995 rounds half-up to 5.0000)
    expect(purchaseOrderTotal([])).toBe("0.0000");
  });

  it("the list row carries the same total", () => {
    const view = {
      id: "1",
      poNo: "PO-1",
      supplierName: "S",
      status: "DRAFT",
      occurredAt: "2026-10-06T10:00:00Z",
      lines: [poLine("2.000000", "10.5000")],
    } as unknown as PurchaseOrder;
    expect(toPurchaseOrderRow(view).totalAmount).toBe("21.0000");
  });
});

describe("supplier invoice totals respect tax-inclusive prices", () => {
  it("exclusive: tax is added on top", () => {
    const a = supplierInvoiceLineAmounts(invLine("10.000000", "100.0000", "150.0000", false));
    expect(a).toEqual({ net: "1000.0000", tax: "150.0000", gross: "1150.0000" });
  });

  it("inclusive: the price already contains the tax, so the total is not inflated", () => {
    const a = supplierInvoiceLineAmounts(invLine("10.000000", "100.0000", "130.4348", true));
    expect(a.gross).toBe("1000.0000");
    expect(a.net).toBe("869.5652");
  });

  it("totals sum every line exactly", () => {
    const totals = supplierInvoiceTotals([
      invLine("1.000000", "0.1000", "0.0000", false),
      invLine("1.000000", "0.2000", "0.0000", false),
    ]);
    expect(totals).toEqual({ subtotal: "0.3000", tax: "0.0000", total: "0.3000" });
  });
});

describe("direct purchase total", () => {
  it("is exact", () => {
    expect(directPurchaseTotal([dpLine("3.000000", "0.1000"), dpLine("2.500000", "70.0000")])).toBe(
      "175.3000",
    );
  });
});
