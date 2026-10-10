import type { StatusMeta } from "@/domain/status";
import { MONEY_SCALE, lineTotal, subtractDecimals, sumDecimals } from "@/domain/decimal";
import type { components } from "@/generated/schema";

export type SupplierInvoice = components["schemas"]["SupplierInvoiceResponse"];
export type InvoicePaymentStatus = SupplierInvoice["paymentStatus"];

export const INVOICE_PAYMENT_STATUS: Record<InvoicePaymentStatus, StatusMeta> = {
  UNPAID: { label: "Unpaid", tone: "danger" },
  PARTIALLY_PAID: { label: "Partially paid", tone: "neutral" },
  PAID: { label: "Paid", tone: "success" },
};

type SupplierInvoiceLine = SupplierInvoice["lines"][number];

/** What one line is worth and how much of it is tax: a tax-inclusive price already contains its tax. */
export function supplierInvoiceLineAmounts(line: SupplierInvoiceLine): {
  net: string;
  tax: string;
  gross: string;
} {
  const value = lineTotal(line.quantity, line.unitCost);
  const gross = line.priceInclusive ? value : sumDecimals([value, line.taxAmount], MONEY_SCALE);
  return { net: subtractDecimals(gross, line.taxAmount, MONEY_SCALE), tax: line.taxAmount, gross };
}

export function supplierInvoiceTotals(lines: readonly SupplierInvoiceLine[]): {
  subtotal: string;
  tax: string;
  total: string;
} {
  const amounts = lines.map(supplierInvoiceLineAmounts);
  return {
    subtotal: sumDecimals(
      amounts.map((a) => a.net),
      MONEY_SCALE,
    ),
    tax: sumDecimals(
      amounts.map((a) => a.tax),
      MONEY_SCALE,
    ),
    total: sumDecimals(
      amounts.map((a) => a.gross),
      MONEY_SCALE,
    ),
  };
}

export type SupplierInvoiceRow = {
  id: string;
  invoiceNo: string;
  supplierInvoiceNo: string;
  supplierName: string;
  invoiceDate: string;
  dueDate: string;
  totalAmount: string;
  amountOutstanding: string;
  paymentStatus: InvoicePaymentStatus;
};

export function toSupplierInvoiceRow(view: SupplierInvoice): SupplierInvoiceRow {
  return {
    id: view.id,
    invoiceNo: view.invoiceNo,
    supplierInvoiceNo: view.supplierInvoiceNo,
    supplierName: view.supplierName,
    invoiceDate: view.invoiceDate,
    dueDate: view.dueDate,
    totalAmount: supplierInvoiceTotals(view.lines).total,
    amountOutstanding: view.amountOutstanding,
    paymentStatus: view.paymentStatus,
  };
}

export type SupplierInvoiceDetail = SupplierInvoice;

export function toSupplierInvoiceDetail(view: SupplierInvoice): SupplierInvoiceDetail {
  return view;
}

/** One goods receipt line as the invoice form shows it. */
export type InvoiceableLine = {
  id: string;
  productCode: string;
  productName: string;
  uomCode: string;
  quantity: string;
  unitCost: string;
};

/** The receipt an invoice is recorded against: who supplied it and which of its lines can be billed. */
export type InvoiceableReceipt = {
  id: string;
  grnNo: string;
  supplierId: string;
  supplierName: string;
  branchId: string;
  warehouseCode: string;
  occurredAt: string;
  isReversal: boolean;
  lines: InvoiceableLine[];
};

export function toInvoiceableReceipt(
  view: components["schemas"]["GoodsReceiptResponse"],
): InvoiceableReceipt {
  return {
    id: view.id,
    grnNo: view.grnNo,
    supplierId: view.supplierId,
    supplierName: view.supplierName,
    branchId: view.branchId,
    warehouseCode: view.warehouseCode,
    occurredAt: view.occurredAt,
    isReversal: Boolean(view.reversalOfId),
    lines: view.lines.map((line) => ({
      id: line.id,
      productCode: line.productCode,
      productName: line.productName,
      uomCode: line.uomCode,
      quantity: line.quantity,
      unitCost: line.unitCost,
    })),
  };
}
