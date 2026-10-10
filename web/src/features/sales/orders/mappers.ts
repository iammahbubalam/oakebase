import { MONEY_SCALE, lineTotal, sumDecimals } from "@/domain/decimal";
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

type SalesOrderLine = SalesOrder["lines"][number];

/** The backend's line total when it sent one, else ordered quantity × price; `null` while the line is unpriced. */
export function salesOrderLineTotal(line: SalesOrderLine): string | null {
  if (line.lineTotal) return line.lineTotal;
  return line.unitPrice ? lineTotal(line.orderedQuantity, line.unitPrice) : null;
}

/** Sum of the priced lines (an unpriced DRAFT line counts as nothing yet). */
export function salesOrderTotal(lines: readonly SalesOrderLine[]): string {
  return sumDecimals(
    lines.flatMap((line) => salesOrderLineTotal(line) ?? []),
    MONEY_SCALE,
  );
}

export function toSalesOrderRow(view: SalesOrder): SalesOrderRow {
  return {
    id: view.id,
    orderNo: view.orderNo,
    customerName: view.customerName,
    warehouseCode: view.warehouseCode,
    totalAmount: salesOrderTotal(view.lines),
    status: view.status,
    occurredAt: view.occurredAt,
  };
}

export type SalesOrderDetail = SalesOrder;

export function toSalesOrderDetail(view: SalesOrder): SalesOrderDetail {
  return view;
}
