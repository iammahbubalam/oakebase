import type { StatusMeta } from "@/domain/status";
import type { components } from "@/generated/schema";

export type SalesOrder = components["schemas"]["SalesOrderResponse"];
export type SOStatus = SalesOrder["status"];

export const SO_STATUS: Record<SOStatus, StatusMeta> = {
  DRAFT: { label: "Draft", tone: "neutral" },
  CONFIRMED: { label: "Confirmed", tone: "neutral" },
  PARTIALLY_DELIVERED: { label: "Partially delivered", tone: "neutral" },
  DELIVERED: { label: "Delivered", tone: "success" },
  CLOSED: { label: "Closed", tone: "neutral" },
  CANCELLED: { label: "Cancelled", tone: "danger" },
};

export type SalesOrderRow = {
  id: string;
  orderNo: string;
  customerName: string;
  warehouseCode: string;
  totalAmount: string;
  status: SOStatus;
  occurredAt: string;
};

export function toSalesOrderRow(view: SalesOrder): SalesOrderRow {
  const totalAmount = view.lines
    .reduce((sum, line) => {
      const lineTotal = line.lineTotal
        ? parseFloat(line.lineTotal)
        : line.unitPrice
          ? parseFloat(line.orderedQuantity) * parseFloat(line.unitPrice)
          : 0;
      return sum + lineTotal;
    }, 0)
    .toFixed(4);

  return {
    id: view.id,
    orderNo: view.orderNo,
    customerName: view.customerName,
    warehouseCode: view.warehouseCode,
    totalAmount,
    status: view.status,
    occurredAt: view.occurredAt,
  };
}

export type SalesOrderDetail = SalesOrder;

export function toSalesOrderDetail(view: SalesOrder): SalesOrderDetail {
  return view;
}
