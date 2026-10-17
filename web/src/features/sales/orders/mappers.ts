import { MONEY_SCALE, QUANTITY_SCALE, compareDecimals, lineTotal, sumDecimals } from "@/domain/decimal";
import { baseUnitCode, type BaseUnitCodes } from "@/domain/units";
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
  locationCode: string;
  totalAmount: string;
  status: SOStatus;
  occurredAt: string;
  /** The day the goods are wanted (`YYYY-MM-DD`), when the order says one. */
  scheduledFor: string | null;
};

type SalesOrderLine = SalesOrder["lines"][number];

/**
 * How an order line reads. The quote is shown the way it was entered ("2 CTN at ৳500 per CTN"); stock, deliveries
 * and invoices count in the product's base unit, so when the entered unit is not the base unit the base quantity is
 * shown beside it ("= 24 pcs") and delivered is in base units. `baseCode` is "" when the user may not read the
 * product — then the base quantity is shown without a unit rather than with the wrong one.
 */
export type SalesOrderLineUnits = {
  enteredQuantity: string;
  enteredUnit: string;
  enteredUnitPrice: string | null;
  /** Set only when the entered unit differs from the base unit. */
  baseQuantity: string | null;
  baseUnit: string;
  /** Delivered, in the base unit. */
  deliveredQuantity: string;
};

export function salesOrderLineUnits(line: SalesOrderLine, baseUnits: BaseUnitCodes): SalesOrderLineUnits {
  const differs = compareDecimals(line.enteredQuantity, line.orderedQuantity, QUANTITY_SCALE) !== 0;
  const baseCode = baseUnitCode(baseUnits, line.productId);
  return {
    enteredQuantity: line.enteredQuantity,
    enteredUnit: line.uomCode,
    enteredUnitPrice: line.enteredUnitPrice ?? null,
    baseQuantity: differs ? line.orderedQuantity : null,
    baseUnit: differs ? baseCode : line.uomCode,
    deliveredQuantity: line.deliveredQuantity,
  };
}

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
    locationCode: view.locationCode,
    totalAmount: salesOrderTotal(view.lines),
    status: view.status,
    occurredAt: view.occurredAt,
    scheduledFor: view.scheduledFor ?? null,
  };
}

export type SalesOrderDetail = SalesOrder;

export function toSalesOrderDetail(view: SalesOrder): SalesOrderDetail {
  return view;
}
