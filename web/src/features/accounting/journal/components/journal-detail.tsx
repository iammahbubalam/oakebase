import Link from "next/link";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { orgPath } from "@/lib/url/org-path";
import type { JournalEntryView } from "../mappers";
import { SOURCE_TYPE_LABELS, canReverseType, journalSourceHref } from "../source-document";
import { EntryLines } from "./entry-lines";
import { ReverseEntryButton } from "./reverse-entry-button.client";

/** One journal entry: where it came from, its lines, and — for what a person posted — *Reverse*. */
export function JournalDetail({
  entry,
  organizationId,
  orgSlug,
  currency,
  timeZone,
  canPost,
}: {
  entry: JournalEntryView;
  organizationId: string;
  orgSlug: string;
  currency: string | null;
  timeZone: string | null;
  canPost: boolean;
}) {
  const sourceHref = journalSourceHref(orgSlug, entry.sourceDocType, entry.sourceDocId);
  const isReversal = Boolean(entry.reversalOfId);
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/accounting")} className="hover:underline">
          Accounting
        </Link>
        <span aria-hidden> / </span>
        <Link href={orgPath(orgSlug, "/accounting/journal")} className="hover:underline">
          Journal
        </Link>
        <span aria-hidden> / </span>
        <span className="font-mono text-xs">{entry.entryNo}</span>
      </nav>
      <PageHeader
        title={`Journal entry ${entry.entryNo}`}
        actions={
          <div className="flex items-center gap-2">
            {isReversal && <StatusBadge label="Reversal" tone="danger" />}
            {canPost && canReverseType(entry.sourceDocType) && !isReversal && (
              <ReverseEntryButton
                organizationId={organizationId}
                timeZone={timeZone}
                entry={{ id: entry.id, entryNo: entry.entryNo }}
              />
            )}
          </div>
        }
      />
      <div className="space-y-6">
        <DetailSection title="Entry">
          <DetailField label="Date" value={<DateTimeText instant={entry.occurredAt} timeZone={timeZone} />} />
          <DetailField
            label="From"
            value={
              sourceHref ? (
                <Link className="underline" href={sourceHref}>
                  {SOURCE_TYPE_LABELS[entry.sourceDocType] ?? entry.sourceDocType}
                </Link>
              ) : (
                (SOURCE_TYPE_LABELS[entry.sourceDocType] ?? entry.sourceDocType)
              )
            }
          />
          {entry.reversalOfId && (
            <DetailField
              label="Reverses"
              value={
                <Link
                  className="underline"
                  href={orgPath(orgSlug, `/accounting/journal/${entry.reversalOfId}`)}
                >
                  the original entry
                </Link>
              }
            />
          )}
          <DetailField label="Memo" value={entry.memo} />
        </DetailSection>
        <EntryLines lines={entry.lines} currency={currency} />
      </div>
    </>
  );
}
