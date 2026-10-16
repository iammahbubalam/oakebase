import { MONEY_SCALE, compareDecimals } from "@/domain/decimal";
import type { components } from "@/generated/schema";
import type { SalesInvoice } from "../invoices/mappers";

export type CustomerReceipt = components["schemas"]["CustomerReceiptResponse"];
export type ReceiptMethod = CustomerReceipt["paymentMethod"];

export const RECEIPT_METHOD_LABELS: Record<ReceiptMethod, string> = {
  CASH: "Cash",
  BANK_TRANSFER: "Bank transfer",
  MOBILE_BANKING: "Mobile banking",
  CHEQUE: "Cheque",
};

export type CustomerReceiptRow = {
  id: string;
  receiptNo: string;
  customerName: string;
  amount: string;
  paymentMethod: ReceiptMethod;
  reference: string | null;
  occurredAt: string;
};

export function toCustomerReceiptRow(view: CustomerReceipt): CustomerReceiptRow {
  return {
    id: view.id,
    receiptNo: view.receiptNo,
    customerName: view.customerName,
    amount: view.amount,
    paymentMethod: view.paymentMethod,
    reference: view.reference,
    occurredAt: view.occurredAt,
  };
}

export type CustomerReceiptDetail = CustomerReceipt;

/** An invoice the customer still owes, as the receipt form and the "choose an invoice" list show it. */
export type ReceivableInvoice = {
  id: string;
  invoiceNo: string;
  customerId: string;
  customerName: string;
  locationId: string;
  occurredAt: string;
  outstanding: string;
};

export function toReceivableInvoice(view: SalesInvoice): ReceivableInvoice {
  return {
    id: view.id,
    invoiceNo: view.invoiceNo,
    customerId: view.customerId,
    customerName: view.customerName,
    locationId: view.locationId,
    occurredAt: view.occurredAt,
    outstanding: view.amountOutstanding,
  };
}

/** Something is still owed on it (the backend says PAID once fully allocated). */
export function isOwed(invoice: Pick<ReceivableInvoice, "outstanding">): boolean {
  return compareDecimals(invoice.outstanding, "0", MONEY_SCALE) > 0;
}
