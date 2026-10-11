import "server-only";
import { attempt } from "@/data/api/attempt";
import { loadDocumentEntries } from "../loaders";
import { DocumentJournal } from "./document-journal";

/**
 * The "Journal" section under a document: loads what the document posted and shows it. For users who may read
 * accounting only; nothing (no heading, no error) when they may not, or the document posted nothing. Put it inside a
 * `<Suspense>` so the document itself is not held up by the extra read.
 */
export async function DocumentJournalSection({
  canRead,
  organizationId,
  orgSlug,
  sourceDocType,
  sourceDocId,
  currency,
  timeZone,
}: {
  canRead: boolean;
  organizationId: string;
  orgSlug: string;
  /** What the backend posts it under: `SALES_INVOICE`, `DELIVERY`, `RECEIPT`, `GRN`, `SUPPLIER_INVOICE`, `DIRECT_PURCHASE`, `PAYMENT`. */
  sourceDocType: string;
  sourceDocId: string;
  currency: string | null;
  timeZone: string | null;
}) {
  if (!canRead) return null;
  const entries = await attempt(() => loadDocumentEntries(organizationId, sourceDocType, sourceDocId));
  if (!entries.ok) return null;
  return <DocumentJournal entries={entries.data} orgSlug={orgSlug} currency={currency} timeZone={timeZone} />;
}
