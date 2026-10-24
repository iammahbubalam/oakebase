import { MONEY_SCALE, compareDecimals } from "@/domain/decimal";
import type { components } from "@/generated/schema";
import type { DirectPurchase } from "../direct/mappers";
import type { SupplierInvoice } from "../invoices/mappers";

export type SupplierPayment = components["schemas"]["SupplierPaymentResponse"];
export type PaymentMethod = SupplierPayment["paymentMethod"];
export type PaidDocumentType = NonNullable<SupplierPayment["paidDocumentType"]>;

export const PAYMENT_METHOD_LABELS: Record<PaymentMethod, string> = {
  CASH: "Cash",
  BANK_TRANSFER: "Bank transfer",
  MOBILE_BANKING: "Mobile banking",
  CHEQUE: "Cheque",
};

export const PAID_DOCUMENT_LABELS: Record<PaidDocumentType, string> = {
  SUPPLIER_INVOICE: "Supplier invoice",
  DIRECT_PURCHASE: "Direct purchase",
};

export type SupplierPaymentRow = {
  id: string;
  paymentNo: string;
  supplierName: string;
  amount: string;
  paymentMethod: PaymentMethod;
  paymentMethodLabel: string;
  reference: string | null;
  /** Null for an advance, or a payment that settled several bills (the API says so; the list shows a dash). */
  paidDocumentType: PaidDocumentType | null;
  paidDocumentId: string | null;
  occurredAt: string;
};

export function toSupplierPaymentRow(view: SupplierPayment): SupplierPaymentRow {
  return {
    id: view.id,
    paymentNo: view.paymentNo,
    supplierName: view.supplierName,
    amount: view.amount,
    paymentMethod: view.paymentMethod,
    paymentMethodLabel: PAYMENT_METHOD_LABELS[view.paymentMethod] ?? view.paymentMethod,
    reference: view.reference,
    paidDocumentType: view.paidDocumentType,
    paidDocumentId: view.paidDocumentId,
    occurredAt: view.occurredAt,
  };
}

export type SupplierPaymentDetail = SupplierPayment;

export function toSupplierPaymentDetail(view: SupplierPayment): SupplierPaymentDetail {
  return view;
}

/** A document that can be paid, as the payment form and the "choose a document" list show it. */
export type PayableDocument = {
  type: PaidDocumentType;
  id: string;
  number: string;
  supplierId: string;
  supplierName: string;
  occurredAt: string;
  outstanding: string;
};

export function invoiceToPayable(view: SupplierInvoice): PayableDocument {
  return {
    type: "SUPPLIER_INVOICE",
    id: view.id,
    number: view.invoiceNo,
    supplierId: view.supplierId,
    supplierName: view.supplierName,
    occurredAt: view.occurredAt,
    outstanding: view.amountOutstanding,
  };
}

export function directPurchaseToPayable(view: DirectPurchase): PayableDocument {
  return {
    type: "DIRECT_PURCHASE",
    id: view.id,
    number: view.referenceNo,
    supplierId: view.supplierId,
    supplierName: view.supplierName,
    occurredAt: view.occurredAt,
    outstanding: view.amountOutstanding,
  };
}

/** Something is still owed on it (the backend says PAID once fully allocated). */
export function isOpen(document: Pick<PayableDocument, "outstanding">): boolean {
  return compareDecimals(document.outstanding, "0", MONEY_SCALE) > 0;
}
