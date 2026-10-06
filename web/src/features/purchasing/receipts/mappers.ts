import type { components } from "@/generated/schema";

export type GoodsReceiptResponse = components["schemas"]["GoodsReceiptResponse"];

export type GoodsReceiptRow = {
  id: string;
  poId: string;
  supplierName: string;
  occurredAt: string;
};

export function toGoodsReceiptRow(view: GoodsReceiptResponse): GoodsReceiptRow {
  return {
    id: view.id,
    poId: view.purchaseOrderId,
    supplierName: view.supplierName,
    occurredAt: view.occurredAt,
  };
}

export type GoodsReceiptDetail = GoodsReceiptResponse;

export function toGoodsReceiptDetail(view: GoodsReceiptResponse): GoodsReceiptDetail {
  return view;
}
