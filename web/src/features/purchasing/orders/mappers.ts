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
    totalAmount: view.lines
      .reduce(
        (sum, line) => sum + parseFloat(line.orderedQuantity) * parseFloat(line.unitCost),
        0,
      )
      .toFixed(4),
  };
}

export type PurchaseOrderDetail = PurchaseOrder;

export function toPurchaseOrderDetail(view: PurchaseOrder): PurchaseOrderDetail {
  return view;
}
