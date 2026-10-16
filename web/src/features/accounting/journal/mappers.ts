import { MONEY_SCALE, sumDecimals } from "@/domain/decimal";
import type { components } from "@/generated/schema";

export type JournalEntryView = components["schemas"]["JournalEntryView"];
export type JournalLineView = JournalEntryView["lines"][number];

export type JournalEntryRow = {
  id: string;
  entryNo: string;
  occurredAt: string;
  sourceDocType: string;
  sourceDocId: string | null;
  reversalOfId: string | null;
  memo: string | null;
  /** What the entry moved: the sum of its debits (equal to the sum of its credits). */
  total: string;
};

/** The sum of a side of an entry, exact. */
export function entryTotal(
  lines: readonly Pick<JournalLineView, "debit" | "credit">[],
  side: "debit" | "credit",
): string {
  return sumDecimals(
    lines.map((l) => l[side]),
    MONEY_SCALE,
  );
}

export function toJournalEntryRow(view: JournalEntryView): JournalEntryRow {
  return {
    id: view.id,
    entryNo: view.entryNo,
    occurredAt: view.occurredAt,
    sourceDocType: view.sourceDocType,
    sourceDocId: view.sourceDocId,
    reversalOfId: view.reversalOfId,
    memo: view.memo,
    total: entryTotal(view.lines, "debit"),
  };
}

/** "Gulshan shop · North": the place and org unit a line was stamped with, by name; "—" when neither was (or neither is readable). */
export function lineTagLabel(
  line: Pick<JournalLineView, "locationId" | "orgUnitId">,
  names: { places: Readonly<Record<string, string>>; orgUnits: Readonly<Record<string, string>> },
): string {
  const parts = [
    line.locationId ? names.places[line.locationId] : undefined,
    line.orgUnitId ? names.orgUnits[line.orgUnitId] : undefined,
  ].filter(Boolean);
  return parts.length > 0 ? parts.join(" · ") : "—";
}
