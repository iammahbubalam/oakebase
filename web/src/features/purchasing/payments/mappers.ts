import type { components } from "@/generated/schema";

export type SupplierPayment = components["schemas"]["SupplierPaymentResponse"];
export type PaymentMethod = SupplierPayment["paymentMethod"];
export type PaidDocumentType = SupplierPayment["paidDocumentType"];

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
  paidDocumentType: PaidDocumentType;
  paidDocumentId: string;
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
