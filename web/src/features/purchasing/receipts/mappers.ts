import { QUANTITY_SCALE, compareDecimals, subtractDecimals } from "@/domain/decimal";
import type { components } from "@/generated/schema";
import type { PurchaseOrder } from "../orders/mappers";

export type GoodsReceipt = components["schemas"]["GoodsReceiptResponse"];

export type GoodsReceiptRow = {
  id: string;
  grnNo: string;
  supplierName: string;
  warehouseCode: string;
  purchaseOrderId: string;
  occurredAt: string;
  isReversal: boolean;
  itemCount: number;
};

export function toGoodsReceiptRow(view: GoodsReceipt): GoodsReceiptRow {
  return {
    id: view.id,
    grnNo: view.grnNo,
    supplierName: view.supplierName,
    warehouseCode: view.warehouseCode,
    purchaseOrderId: view.purchaseOrderId,
    occurredAt: view.occurredAt,
    isReversal: Boolean(view.reversalOfId),
    itemCount: view.lines.length,
  };
}

export type GoodsReceiptDetail = GoodsReceipt;

export function toGoodsReceiptDetail(view: GoodsReceipt): GoodsReceiptDetail {
  return view;
}

/**
 * One purchase order line that still has something to receive, as the receive form shows it. Quantities and costs are
 * in the product's **base** unit (the backend keeps order lines that way, whatever unit the order was entered in), so
 * `uomId` / `uomCode` are the base unit: the form sends that id and the backend does not convert a second time.
 */
export type ReceivableLine = {
  id: string;
  productId: string;
  productCode: string;
  productName: string;
  uomId: string;
  uomCode: string;
  ordered: string;
  received: string;
  remaining: string;
  unitCost: string;
  batchTracked: boolean;
};

/** Ordered minus already received, exact. */
export function remainingQuantity(line: PurchaseOrder["lines"][number]): string {
  return subtractDecimals(line.orderedQuantity, line.receivedQuantity, QUANTITY_SCALE);
}

/** The lines of an order that can still be received (remaining above zero), in order. */
export function toReceivableLines(
  order: PurchaseOrder,
  isBatchTracked: (productId: string) => boolean,
  baseUnitOf: (productId: string) => { uomId: string; code: string } | undefined,
): ReceivableLine[] {
  return order.lines.flatMap((line) => {
    const remaining = remainingQuantity(line);
    if (compareDecimals(remaining, "0", QUANTITY_SCALE) <= 0) return [];
    // The base unit when it is known; the line's own (entered) unit only when the user may not read the product.
    const base = baseUnitOf(line.productId);
    return [
      {
        id: line.id,
        productId: line.productId,
        productCode: line.productCode,
        productName: line.productName,
        uomId: base?.uomId ?? line.uomId,
        uomCode: base?.code ?? line.uomCode,
        ordered: line.orderedQuantity,
        received: line.receivedQuantity,
        remaining,
        unitCost: line.unitCost,
        batchTracked: isBatchTracked(line.productId),
      },
    ];
  });
}

/** How a receipt relates to its reversal: it was reversed by one, or it is the reversal of one. */
export type ReversalLink =
  | { kind: "reversed"; by: { id: string; grnNo: string } }
  | { kind: "reversal"; of: { id: string; grnNo: string } }
  | { kind: "none" };

/**
 * A reversal is a receipt of its own (`reversalOfId`) and the original carries no flag: find the link among the
 * order's receipts so the page can say "Reversed by GRN-…" instead of offering Reverse again.
 */
export function reversalLinkOf(
  receipt: Pick<GoodsReceipt, "id" | "reversalOfId">,
  siblings: readonly Pick<GoodsReceipt, "id" | "grnNo" | "reversalOfId">[],
): ReversalLink {
  if (receipt.reversalOfId) {
    const original = siblings.find((s) => s.id === receipt.reversalOfId);
    return original ? { kind: "reversal", of: { id: original.id, grnNo: original.grnNo } } : { kind: "none" };
  }
  const mirror = siblings.find((s) => s.reversalOfId === receipt.id);
  return mirror ? { kind: "reversed", by: { id: mirror.id, grnNo: mirror.grnNo } } : { kind: "none" };
}
