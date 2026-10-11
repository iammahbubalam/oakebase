import { baseUnitCode, type BaseUnitCodes } from "@/domain/units";
import { QUANTITY_SCALE, compareDecimals, subtractDecimals } from "@/domain/decimal";
import type { components } from "@/generated/schema";
import type { SalesOrder } from "../orders/mappers";

export type Delivery = components["schemas"]["DeliveryResponse"];

export type DeliveryRow = {
  id: string;
  deliveryNo: string;
  customerName: string;
  warehouseCode: string;
  salesOrderId: string;
  occurredAt: string;
  isReversal: boolean;
  itemCount: number;
};

export function toDeliveryRow(view: Delivery): DeliveryRow {
  return {
    id: view.id,
    deliveryNo: view.deliveryNo,
    customerName: view.customerName,
    warehouseCode: view.warehouseCode,
    salesOrderId: view.salesOrderId,
    occurredAt: view.occurredAt,
    isReversal: Boolean(view.reversalOfId),
    itemCount: view.lines.length,
  };
}

export type DeliveryDetail = Delivery;

export function toDeliveryDetail(view: Delivery): DeliveryDetail {
  return view;
}

/** One sales order line that still has something to deliver, as the deliver form shows it. */
export type DeliverableLine = {
  id: string;
  productCode: string;
  productName: string;
  /** The product's base unit (quantities here are in it, not in the unit the order was entered in); "" if unknown. */
  uomCode: string;
  ordered: string;
  delivered: string;
  remaining: string;
  unitPrice: string | null;
};

/** Ordered minus already delivered, exact. */
export function remainingToDeliver(line: SalesOrder["lines"][number]): string {
  return subtractDecimals(line.orderedQuantity, line.deliveredQuantity, QUANTITY_SCALE);
}

/** The lines of an order that can still be delivered (remaining above zero), in order. */
export function toDeliverableLines(order: SalesOrder, baseUnits: BaseUnitCodes): DeliverableLine[] {
  return order.lines.flatMap((line) => {
    const remaining = remainingToDeliver(line);
    if (compareDecimals(remaining, "0", QUANTITY_SCALE) <= 0) return [];
    return [
      {
        id: line.id,
        productCode: line.productCode,
        productName: line.productName,
        uomCode: baseUnitCode(baseUnits, line.productId),
        ordered: line.orderedQuantity,
        delivered: line.deliveredQuantity,
        remaining,
        unitPrice: line.unitPrice ?? null,
      },
    ];
  });
}

/** How a delivery relates to its reversal: it was reversed by one, or it is the reversal of one. */
export type ReversalLink =
  | { kind: "reversed"; by: { id: string; deliveryNo: string } }
  | { kind: "reversal"; of: { id: string; deliveryNo: string } }
  | { kind: "none" };

/**
 * A reversal is a delivery of its own (`reversalOfId`), and the original carries no flag: find the link
 * among the order's deliveries so the page can say "Reversed by DLV-…" instead of offering Reverse again.
 */
export function reversalLinkOf(
  delivery: Pick<Delivery, "id" | "reversalOfId">,
  siblings: readonly Pick<Delivery, "id" | "deliveryNo" | "reversalOfId">[],
): ReversalLink {
  if (delivery.reversalOfId) {
    const original = siblings.find((s) => s.id === delivery.reversalOfId);
    return original
      ? { kind: "reversal", of: { id: original.id, deliveryNo: original.deliveryNo } }
      : { kind: "none" };
  }
  const mirror = siblings.find((s) => s.reversalOfId === delivery.id);
  return mirror
    ? { kind: "reversed", by: { id: mirror.id, deliveryNo: mirror.deliveryNo } }
    : { kind: "none" };
}
