import type { components } from "@/generated/schema";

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
