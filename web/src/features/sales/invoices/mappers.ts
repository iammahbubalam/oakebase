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
import type { Delivery } from "../deliveries/mappers";

export type SalesInvoice = components["schemas"]["SalesInvoiceResponse"];
export type SalesPaymentStatus = SalesInvoice["paymentStatus"];

export const SALES_PAYMENT_STATUS: Record<SalesPaymentStatus, StatusMeta> = {
  UNPAID: { label: "Unpaid", tone: "danger" },
  PARTIALLY_PAID: { label: "Partially paid", tone: "neutral" },
  PAID: { label: "Paid", tone: "success" },
};

type InvoiceLine = SalesInvoice["lines"][number];

/** Quantity × price, exact (rounded half-up at 4 decimals like the backend). */
export function salesInvoiceLineTotal(line: Pick<InvoiceLine, "quantity" | "unitPrice">): string {
  return lineTotal(line.quantity, line.unitPrice);
}

export function salesInvoiceTotal(lines: readonly Pick<InvoiceLine, "quantity" | "unitPrice">[]): string {
  return sumDecimals(lines.map(salesInvoiceLineTotal), MONEY_SCALE);
}

export type SalesInvoiceRow = {
  id: string;
  invoiceNo: string;
  customerName: string;
  occurredAt: string;
  totalAmount: string;
  amountOutstanding: string;
  paymentStatus: SalesPaymentStatus;
};

export function toSalesInvoiceRow(view: SalesInvoice): SalesInvoiceRow {
  return {
    id: view.id,
    invoiceNo: view.invoiceNo,
    customerName: view.customerName,
    occurredAt: view.occurredAt,
    totalAmount: salesInvoiceTotal(view.lines),
    amountOutstanding: view.amountOutstanding,
    paymentStatus: view.paymentStatus,
  };
}

/** Can an invoice still be recorded against it? Not once fully invoiced, and never for a reversed delivery or a reversal. */
export function canInvoiceDeliveryStatus(status: Delivery["invoiceStatus"]): boolean {
  return status === "NOT_INVOICED" || status === "PARTIALLY_INVOICED";
}

/** What the delivery's invoicing state is called on its page. */
export const DELIVERY_INVOICE_STATUS_LABELS: Record<Delivery["invoiceStatus"], string> = {
  NOT_INVOICED: "Not invoiced yet",
  PARTIALLY_INVOICED: "Partly invoiced",
  INVOICED: "Invoiced",
  NOT_BILLABLE: "Cannot be invoiced (reversed)",
};

export type SalesInvoiceDetail = SalesInvoice;

/** One delivery line as the invoice form shows it: what left, and the order's price for it. */
export type InvoiceableLine = {
  id: string;
  productCode: string;
  productName: string;
  /** The product's base unit (quantities and the price are per base unit); "" if unknown. */
  uomCode: string;
  /** What is still unbilled on the line (delivered minus already invoiced): the pre-fill and the limit. */
  quantity: string;
  /** What was delivered. */
  delivered: string;
  unitPrice: string;
};

/** The delivery an invoice is recorded against: who it was for and which of its lines can be billed. */
export type InvoiceableDelivery = {
  id: string;
  deliveryNo: string;
  customerId: string;
  customerName: string;
  branchId: string;
  warehouseId: string;
  warehouseCode: string;
  occurredAt: string;
  isReversal: boolean;
  /** Whether the delivery can still be billed (`invoiceStatus`, F-006). */
  invoiceStatus: Delivery["invoiceStatus"];
  lines: InvoiceableLine[];
};

/** `priceOf` gives the order's price for an order line (the delivery itself carries the cost, not the price). */
export function toInvoiceableDelivery(
  view: Delivery,
  priceOf: (salesOrderLineId: string) => string,
  baseUnits: BaseUnitCodes,
): InvoiceableDelivery {
  return {
    id: view.id,
    deliveryNo: view.deliveryNo,
    customerId: view.customerId,
    customerName: view.customerName,
    branchId: view.branchId,
    warehouseId: view.warehouseId,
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
        delivered: line.quantity,
        unitPrice: priceOf(line.salesOrderLineId),
      }))
      .filter((line) => compareDecimals(line.quantity, "0", QUANTITY_SCALE) > 0),
  };
}
