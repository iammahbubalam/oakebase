import { describe, expect, it } from "vitest";
import {
  canInvoiceStatus,
  toInvoiceableReceipt,
  toSupplierInvoiceRow,
  type SupplierInvoice,
} from "./mappers";

const sampleInvoice: SupplierInvoice = {
  id: "inv-1",
  organizationId: "org-1",
  createdBy: null,
  supplierId: "sup-1",
  supplierCode: "SUP-001",
  supplierName: "Acme Supplies",
  invoiceNo: "SINV-2026-0001",
  supplierInvoiceNo: "INV-99882",
  invoiceDate: "2026-10-06",
  dueDate: "2026-11-06",
  occurredAt: "2026-10-06T10:00:00Z",
  memo: "Raw materials invoice",
  createdAt: "2026-10-06T10:00:00Z",
  paymentStatus: "UNPAID",
  amountOutstanding: "1000.0000",
  instalments: [],
  lines: [
    {
      id: "line-1",
      lineNo: 1,
      goodsReceiptLineId: "grn-line-1",
      productId: "p-1",
      productCode: "P-100",
      productName: "Sugar",
      quantity: "20.0000",
      unitCost: "50.0000",
      taxCodeId: null,
      taxRate: "0.0000",
      priceInclusive: false,
      taxAmount: "0.0000",
    },
  ],
};

describe("supplier invoices mappers", () => {
  it("maps SupplierInvoice to SupplierInvoiceRow", () => {
    const row = toSupplierInvoiceRow(sampleInvoice);
    expect(row.id).toBe("inv-1");
    expect(row.invoiceNo).toBe("SINV-2026-0001");
    expect(row.supplierInvoiceNo).toBe("INV-99882");
    expect(row.supplierName).toBe("Acme Supplies");
    expect(row.totalAmount).toBe("1000.0000");
    expect(row.amountOutstanding).toBe("1000.0000");
    expect(row.paymentStatus).toBe("UNPAID");
  });
});

describe("what a receipt still offers to invoice (F-006)", () => {
  const view = {
    id: "g-1",
    grnNo: "GRN-1",
    supplierId: "s-1",
    supplierName: "Tea Co",
    location: { id: "wh-1", code: "WH-A", name: "A" },
    occurredAt: "2026-10-10T08:00:00Z",
    reversalOfId: null,
    invoiceStatus: "PARTIALLY_INVOICED",
    lines: [
      {
        id: "l-1",
        productCode: "T",
        productName: "Tea",
        uomCode: "pack",
        quantity: "10.000000",
        billedQuantity: "4.000000",
        unitCost: "50.0000",
      },
      {
        id: "l-2",
        productCode: "R",
        productName: "Rice",
        uomCode: "bag",
        quantity: "3.000000",
        billedQuantity: "3.000000",
        unitCost: "120.0000",
      },
    ],
  } as unknown as Parameters<typeof toInvoiceableReceipt>[0];

  it("offers what is still unbilled, drops a fully billed line, and keeps what was received", () => {
    const receipt = toInvoiceableReceipt(view);
    expect(receipt.lines).toHaveLength(1);
    expect(receipt.lines[0]).toMatchObject({ id: "l-1", quantity: "6.000000", received: "10.000000" });
    expect(receipt.invoiceStatus).toBe("PARTIALLY_INVOICED");
  });

  it("labels quantities with the base unit (what the receipt counts in), not the unit the order was entered in", () => {
    const withBase = toInvoiceableReceipt(
      { ...view, lines: [{ ...view.lines[0]!, productId: "p-1", uomCode: "CTN" }] } as typeof view,
      { "p-1": "pcs" },
    );
    expect(withBase.lines[0]!.uomCode).toBe("pcs");
    expect(toInvoiceableReceipt(view).lines[0]!.uomCode).toBe("");
  });

  it("only a receipt not yet or only partly invoiced can be billed", () => {
    expect(canInvoiceStatus("NOT_INVOICED")).toBe(true);
    expect(canInvoiceStatus("PARTIALLY_INVOICED")).toBe(true);
    expect(canInvoiceStatus("INVOICED")).toBe(false);
    expect(canInvoiceStatus("NOT_BILLABLE")).toBe(false);
  });
});
