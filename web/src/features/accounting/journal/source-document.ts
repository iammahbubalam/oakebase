import type { Route } from "next";
import { orgPath } from "@/lib/url/org-path";

/** What an entry's source says it came from, in words. Anything not listed is shown as it is. */
export const SOURCE_TYPE_LABELS: Record<string, string> = {
  MANUAL: "Manual entry",
  OPENING_BALANCE: "Opening balance",
  REVERSAL: "Reversal",
  DELIVERY: "Delivery",
  SALES_INVOICE: "Sales invoice",
  RECEIPT: "Customer receipt",
  GRN: "Goods receipt",
  SUPPLIER_INVOICE: "Supplier invoice",
  DIRECT_PURCHASE: "Direct purchase",
  PAYMENT: "Supplier payment",
  STOCK_ADJUSTMENT: "Stock adjustment",
  TRANSIT_LOSS: "Lost in transit",
  OPENING_STOCK: "Opening stock",
};

/** The types a user can filter the journal by (the list of what the backend posts under). */
export const FILTERABLE_SOURCE_TYPES = Object.keys(SOURCE_TYPE_LABELS);

/** The page of the document behind an entry; `null` for manual entries, reversals and types without a page. */
export function journalSourceHref(orgSlug: string, type: string, id: string | null): Route | null {
  if (!id) return null;
  switch (type) {
    case "DELIVERY":
      return orgPath(orgSlug, `/sales/deliveries/${id}`);
    case "SALES_INVOICE":
      return orgPath(orgSlug, `/sales/invoices/${id}`);
    case "RECEIPT":
      return orgPath(orgSlug, `/sales/receipts/${id}`);
    case "GRN":
      return orgPath(orgSlug, `/purchasing/receipts/${id}`);
    case "SUPPLIER_INVOICE":
      return orgPath(orgSlug, `/purchasing/invoices/${id}`);
    case "DIRECT_PURCHASE":
      return orgPath(orgSlug, `/purchasing/direct/${id}`);
    case "PAYMENT":
      return orgPath(orgSlug, `/purchasing/payments/${id}`);
    default:
      return null;
  }
}

/** The types that can be reversed from the journal: only what a person posted. Documents are reversed from their own page. */
export function canReverseType(type: string): boolean {
  return type === "MANUAL" || type === "OPENING_BALANCE";
}
