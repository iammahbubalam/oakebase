import type { components } from "@/generated/schema";

export type GoodsReceiptResponse = components["schemas"]["GoodsReceiptResponse"];

export type GoodsReceiptRow = {
  id: string;
  poCode: string;
  supplierName: string;
  occurredAt: string;
  status: string;
};

export function toGoodsReceiptRow(view: GoodsReceiptResponse): GoodsReceiptRow {
  return {
    id: view.id,
    poCode: view.purchaseOrderCode,
    supplierName: view.supplierName,
    occurredAt: view.occurredAt,
    status: view.status,
  };
}

export type GoodsReceiptDetail = GoodsReceiptResponse;

export function toGoodsReceiptDetail(view: GoodsReceiptResponse): GoodsReceiptDetail {
  return view;
}
