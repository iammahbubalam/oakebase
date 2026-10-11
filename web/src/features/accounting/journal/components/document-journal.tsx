import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { orgPath } from "@/lib/url/org-path";
import type { JournalEntryView } from "../mappers";
import { EntryLines } from "./entry-lines";

/**
 * The "Journal" section of a document page: what this document posted to the books (and any reversal of it). Shown to
 * users who may read accounting; empty when the document posted nothing.
 */
export function DocumentJournal({
  entries,
  orgSlug,
  currency,
  timeZone,
}: {
  entries: readonly JournalEntryView[];
  orgSlug: string;
  currency: string | null;
  timeZone: string | null;
}) {
  if (entries.length === 0) return null;
  return (
    <section aria-labelledby="doc-journal" className="mt-8 space-y-3">
      <h2 id="doc-journal" className="text-base font-semibold">
        Journal
      </h2>
      {entries.map((entry) => (
        <div key={entry.id} className="space-y-1">
          <p className="text-sm text-muted-foreground">
            <Link
              className="font-mono text-xs underline"
              href={orgPath(orgSlug, `/accounting/journal/${entry.id}`)}
            >
              {entry.entryNo}
            </Link>{" "}
            · <DateTimeText instant={entry.occurredAt} timeZone={timeZone} />
            {entry.reversalOfId ? " · reversal" : ""}
          </p>
          <EntryLines lines={entry.lines} currency={currency} />
        </div>
      ))}
    </section>
  );
}
