import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toUnitRow, type UnitRow } from "./mappers";

export const fetchUnitsPage: FetchPage<UnitRow> = async (cursor, limit) => {
  const page = await unwrap(api.GET("/api/v1/uoms", { params: { query: { cursor, limit } } }));
  return { items: page.items.map(toUnitRow), nextCursor: page.nextCursor };
};
