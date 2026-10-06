import type { components } from "@/generated/schema";

export type DirectPurchase = components["schemas"]["DirectPurchaseResponse"];
export type DirectPurchasePaymentStatus = DirectPurchase["paymentStatus"];

export type DirectPurchaseRow = {
  id: string;
  referenceNo: string;
  supplierName: string;
  warehouseCode: string;
  totalAmount: string;
  amountOutstanding: string;
  paymentStatus: DirectPurchasePaymentStatus;
  occurredAt: string;
};

export function toDirectPurchaseRow(view: DirectPurchase): DirectPurchaseRow {
  const totalAmount = view.lines
    .reduce((sum, line) => sum + parseFloat(line.quantity) * parseFloat(line.unitCost), 0)
    .toFixed(4);

  return {
    id: view.id,
    referenceNo: view.referenceNo,
    supplierName: view.supplierName,
    warehouseCode: view.warehouseCode,
    totalAmount,
    amountOutstanding: view.amountOutstanding,
    paymentStatus: view.paymentStatus,
    occurredAt: view.occurredAt,
  };
}

export type DirectPurchaseDetail = DirectPurchase;

export function toDirectPurchaseDetail(view: DirectPurchase): DirectPurchaseDetail {
  return view;
}
