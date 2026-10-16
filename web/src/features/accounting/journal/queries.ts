import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toJournalEntryRow, type JournalEntryRow } from "./mappers";
import type { JournalFilters } from "./schemas";

export function fetchJournalPage(
  organizationId: string,
  filters: JournalFilters,
): FetchPage<JournalEntryRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/journal-entries", {
        params: {
          query: {
            organizationId,
            accountId: filters.accountId,
            locationId: filters.locationId,
            orgUnitId: filters.orgUnitId,
            sourceDocType: filters.sourceDocType,
            from: filters.from,
            to: filters.to,
            cursor,
            limit,
          },
        },
      }),
    );
    return { items: page.items.map(toJournalEntryRow), nextCursor: page.nextCursor };
  };
}
