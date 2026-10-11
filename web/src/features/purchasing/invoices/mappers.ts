import { baseUnitCode, type BaseUnitCodes } from "@/domain/units";
import type { StatusMeta } from "@/domain/status";
import {
  MONEY_SCALE,
  QUANTITY_SCALE,
  compareDecimals,
  lineTotal,
  subtractDecimals,
  sumDecimals,
} from "@/domain/decimal";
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
  /** The product's base unit (quantities and costs are per base unit); "" if unknown. */
  uomCode: string;
  /** What is still unbilled on the line (received minus already invoiced): the pre-fill and the limit. */
  quantity: string;
  /** What was received. */
  received: string;
  unitCost: string;
};

/** The receipt an invoice is recorded against: who supplied it and which of its lines can be billed. */
export type InvoiceStatus = components["schemas"]["GoodsReceiptResponse"]["invoiceStatus"];

/** Can an invoice still be recorded against it? Not once fully invoiced, and never for a reversed receipt or a reversal. */
export function canInvoiceStatus(status: InvoiceStatus): boolean {
  return status === "NOT_INVOICED" || status === "PARTIALLY_INVOICED";
}

/** What the receipt's invoicing state is called on its page. */
export const INVOICE_STATUS_LABELS: Record<InvoiceStatus, string> = {
  NOT_INVOICED: "Not invoiced yet",
  PARTIALLY_INVOICED: "Partly invoiced",
  INVOICED: "Invoiced",
  NOT_BILLABLE: "Cannot be invoiced (reversed)",
};

export type InvoiceableReceipt = {
  id: string;
  grnNo: string;
  supplierId: string;
  supplierName: string;
  branchId: string;
  warehouseCode: string;
  occurredAt: string;
  isReversal: boolean;
  /** Whether the receipt can still be billed (`invoiceStatus`, F-006). */
  invoiceStatus: InvoiceStatus;
  lines: InvoiceableLine[];
};

export function toInvoiceableReceipt(
  view: components["schemas"]["GoodsReceiptResponse"],
  baseUnits: BaseUnitCodes = {},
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
    invoiceStatus: view.invoiceStatus,
    // Lines with nothing left to bill are not offered.
    lines: view.lines
      .map((line) => ({
        id: line.id,
        productCode: line.productCode,
        productName: line.productName,
        uomCode: baseUnitCode(baseUnits, line.productId),
        quantity: subtractDecimals(line.quantity, line.billedQuantity, QUANTITY_SCALE),
        received: line.quantity,
        unitCost: line.unitCost,
      }))
      .filter((line) => compareDecimals(line.quantity, "0", QUANTITY_SCALE) > 0),
  };
}
