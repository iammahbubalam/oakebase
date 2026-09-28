import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toTaxCodeRow, type TaxCodeRow } from "./mappers";

export const fetchTaxCodesPage: FetchPage<TaxCodeRow> = async (cursor, limit) => {
  const page = await unwrap(api.GET("/api/v1/tax-codes", { params: { query: { cursor, limit } } }));
  return { items: page.items.map(toTaxCodeRow), nextCursor: page.nextCursor };
};
