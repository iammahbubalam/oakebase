import type { StatusMeta } from "@/domain/status";
import type { components } from "@/generated/schema";

export type SupplierInvoice = components["schemas"]["SupplierInvoiceResponse"];
export type InvoicePaymentStatus = SupplierInvoice["paymentStatus"];

export const INVOICE_PAYMENT_STATUS: Record<InvoicePaymentStatus, StatusMeta> = {
  UNPAID: { label: "Unpaid", tone: "danger" },
  PARTIALLY_PAID: { label: "Partially paid", tone: "neutral" },
  PAID: { label: "Paid", tone: "success" },
};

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
  const totalAmount = view.lines
    .reduce(
      (sum, line) => sum + parseFloat(line.quantity) * parseFloat(line.unitCost) + parseFloat(line.taxAmount),
      0,
    )
    .toFixed(4);

  return {
    id: view.id,
    invoiceNo: view.invoiceNo,
    supplierInvoiceNo: view.supplierInvoiceNo,
    supplierName: view.supplierName,
    invoiceDate: view.invoiceDate,
    dueDate: view.dueDate,
    totalAmount,
    amountOutstanding: view.amountOutstanding,
    paymentStatus: view.paymentStatus,
  };
}

export type SupplierInvoiceDetail = SupplierInvoice;

export function toSupplierInvoiceDetail(view: SupplierInvoice): SupplierInvoiceDetail {
  return view;
}
