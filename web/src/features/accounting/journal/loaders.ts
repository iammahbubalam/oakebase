import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { ApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { journalKeys } from "./keys";
import { toJournalEntryRow, type JournalEntryRow } from "./mappers";
import type { JournalFilters } from "./schemas";

async function loadJournalPage(
  organizationId: string,
  filters: JournalFilters,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<JournalEntryRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/journal-entries", {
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
}

/** The journal's first page for these filters (`from`/`to` already instants), prefetched under its key. */
export async function loadJournalScreen(
  organizationId: string,
  filters: JournalFilters,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, journalKeys.list(organizationId, filters), (cursor, limit) =>
      loadJournalPage(organizationId, filters, cursor, limit),
    ),
  );
}

/** One entry with its lines. Another organization's entry reads as not found (rule F5). */
export async function loadJournalEntry(organizationId: string, id: string) {
  const entry = await unwrap(serverApi.GET("/api/v1/journal-entries/{id}", { params: { path: { id } } }));
  if (entry.organizationId !== organizationId) {
    throw new ApiError(404, { code: "ACCOUNTING.ENTRY_NOT_FOUND", message: "Journal entry not found" });
  }
  return entry;
}

/**
 * The entries a document posted (and anything that reversed them), for the "Journal" section of a document page.
 * Entries of another organization are dropped, so a document of another organization shows nothing.
 */
export async function loadDocumentEntries(
  organizationId: string,
  sourceDocType: string,
  sourceDocId: string,
) {
  const entries = await unwrap(
    serverApi.GET("/api/v1/ledger/entries", {
      params: { query: { organizationId, sourceDocType, sourceDocId } },
    }),
  );
  return entries.filter((entry) => entry.organizationId === organizationId);
}
