import { MONEY_SCALE, lineTotal, sumDecimals } from "@/domain/decimal";
import type { components } from "@/generated/schema";

export type DirectPurchase = components["schemas"]["DirectPurchaseResponse"];
export type DirectPurchasePaymentStatus = DirectPurchase["paymentStatus"];

type DirectPurchaseLine = DirectPurchase["lines"][number];

export function directPurchaseLineTotal(line: DirectPurchaseLine): string {
  return lineTotal(line.quantity, line.unitCost);
}

export function directPurchaseTotal(lines: readonly DirectPurchaseLine[]): string {
  return sumDecimals(lines.map(directPurchaseLineTotal), MONEY_SCALE);
}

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
  return {
    id: view.id,
    referenceNo: view.referenceNo,
    supplierName: view.supplierName,
    warehouseCode: view.warehouseCode,
    totalAmount: directPurchaseTotal(view.lines),
    amountOutstanding: view.amountOutstanding,
    paymentStatus: view.paymentStatus,
    occurredAt: view.occurredAt,
  };
}

export type DirectPurchaseDetail = DirectPurchase;

export function toDirectPurchaseDetail(view: DirectPurchase): DirectPurchaseDetail {
  return view;
}
