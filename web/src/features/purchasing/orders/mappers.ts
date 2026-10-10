import { MONEY_SCALE, lineTotal, sumDecimals } from "@/domain/decimal";
import type { StatusMeta } from "@/domain/status";
import type { components } from "@/generated/schema";

export type PurchaseOrder = components["schemas"]["PurchaseOrderResponse"];
export type POStatus = PurchaseOrder["status"];

export const PO_STATUS: Record<POStatus, StatusMeta> = {
  DRAFT: { label: "Draft", tone: "neutral" },
  APPROVED: { label: "Approved", tone: "neutral" },
  PARTIALLY_RECEIVED: { label: "Partially received", tone: "neutral" },
  RECEIVED: { label: "Received", tone: "success" },
  CANCELLED: { label: "Cancelled", tone: "danger" },
  CLOSED: { label: "Closed", tone: "neutral" },
};

type PurchaseOrderLine = PurchaseOrder["lines"][number];

/** Ordered quantity × unit cost, exact (rounded half-up at 4 decimals like the backend). */
export function purchaseOrderLineTotal(line: PurchaseOrderLine): string {
  return lineTotal(line.orderedQuantity, line.unitCost);
}

export function purchaseOrderTotal(lines: readonly PurchaseOrderLine[]): string {
  return sumDecimals(lines.map(purchaseOrderLineTotal), MONEY_SCALE);
}

export type PurchaseOrderRow = {
  id: string;
  code: string;
  supplierName: string;
  status: POStatus;
  orderDate: string;
  totalAmount: string;
};

export function toPurchaseOrderRow(view: PurchaseOrder): PurchaseOrderRow {
  return {
    id: view.id,
    code: view.poNo,
    supplierName: view.supplierName,
    status: view.status,
    orderDate: view.occurredAt,
    totalAmount: purchaseOrderTotal(view.lines),
  };
}

export type PurchaseOrderDetail = PurchaseOrder;

export function toPurchaseOrderDetail(view: PurchaseOrder): PurchaseOrderDetail {
  return view;
}
