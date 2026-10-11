import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { auditKeys } from "./keys";
import { toAuditRow, type AuditRow } from "./mappers";
import type { AuditFilters } from "./schemas";

async function loadAuditPage(
  filters: AuditFilters,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<AuditRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/audit-log", {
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
}

/** The audit log's first page for these filters, prefetched under its key. The backend answers 403 to anyone but a super administrator. */
export async function loadAuditScreen(filters: AuditFilters): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, auditKeys.list(filters), (cursor, limit) =>
      loadAuditPage(filters, cursor, limit),
    ),
  );
}
