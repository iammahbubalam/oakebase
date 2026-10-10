import type { StatusMeta } from "@/domain/status";
import { MONEY_SCALE, lineTotal, sumDecimals } from "@/domain/decimal";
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

export type SalesInvoiceDetail = SalesInvoice;

/** One delivery line as the invoice form shows it: what left, and the order's price for it. */
export type InvoiceableLine = {
  id: string;
  productCode: string;
  productName: string;
  uomCode: string;
  quantity: string;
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
  lines: InvoiceableLine[];
};

/** `priceOf` gives the order's price for an order line (the delivery itself carries the cost, not the price). */
export function toInvoiceableDelivery(
  view: Delivery,
  priceOf: (salesOrderLineId: string) => string,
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
    lines: view.lines.map((line) => ({
      id: line.id,
      productCode: line.productCode,
      productName: line.productName,
      uomCode: line.uomCode,
      quantity: line.quantity,
      unitPrice: priceOf(line.salesOrderLineId),
    })),
  };
}
