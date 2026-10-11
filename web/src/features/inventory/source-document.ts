import type { Route } from "next";
import { orgPath } from "@/lib/url/org-path";

/** What a stock movement or reservation says it came from, in words. Unknown types are shown as they are. */
export const SOURCE_DOC_LABELS: Record<string, string> = {
  GOODS_RECEIPT: "Goods receipt",
  DIRECT_PURCHASE: "Direct purchase",
  DELIVERY: "Delivery",
  SALES_ORDER: "Sales order",
  ADJUSTMENT: "Adjustment",
  TRANSFER: "Transfer",
};

/** The page of the document behind a movement or reservation; `null` when there is no page for that type. */
export function sourceDocumentHref(orgSlug: string, type: string, id: string): Route | null {
  switch (type) {
    case "GOODS_RECEIPT":
      return orgPath(orgSlug, `/purchasing/receipts/${id}`);
    case "DIRECT_PURCHASE":
      return orgPath(orgSlug, `/purchasing/direct/${id}`);
    case "DELIVERY":
      return orgPath(orgSlug, `/sales/deliveries/${id}`);
    case "SALES_ORDER":
      return orgPath(orgSlug, `/sales/orders/${id}`);
    default:
      return null;
  }
}
