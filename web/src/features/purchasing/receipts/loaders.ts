import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { toGoodsReceiptDetail, type GoodsReceiptDetail } from "./mappers";

export async function loadGoodsReceiptDetail(organizationId: string, id: string): Promise<GoodsReceiptDetail> {
  const view = await unwrap(
    serverApi.GET("/api/v1/goods-receipts/{id}", {
      params: { path: { id }, query: { organizationId } },
    }),
  );
  return toGoodsReceiptDetail(view);
}
