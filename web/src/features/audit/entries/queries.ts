import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toAuditRow, type AuditRow } from "./mappers";
import type { AuditFilters } from "./schemas";

export function fetchAuditPage(filters: AuditFilters): FetchPage<AuditRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/audit-log", {
        params: {
          query: {
            actorId: filters.actorId,
            entityType: filters.entityType,
            entityId: filters.entityId,
            cursor,
            limit,
          },
        },
      }),
    );
    return { items: page.items.map(toAuditRow), nextCursor: page.nextCursor };
  };
}
