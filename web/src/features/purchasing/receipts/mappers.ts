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

/** One purchase order line that still has something to receive, as the receive form shows it. */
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
): ReceivableLine[] {
  return order.lines.flatMap((line) => {
    const remaining = remainingQuantity(line);
    if (compareDecimals(remaining, "0", QUANTITY_SCALE) <= 0) return [];
    return [
      {
        id: line.id,
        productId: line.productId,
        productCode: line.productCode,
        productName: line.productName,
        uomId: line.uomId,
        uomCode: line.uomCode,
        ordered: line.orderedQuantity,
        received: line.receivedQuantity,
        remaining,
        unitCost: line.unitCost,
        batchTracked: isBatchTracked(line.productId),
      },
    ];
  });
}
