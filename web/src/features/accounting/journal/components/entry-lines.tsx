import { MoneyText } from "@/components/patterns/money-text";
import {
  Table,
  TableBody,
  TableCell,
  TableFooter,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { MONEY_SCALE, compareDecimals } from "@/domain/decimal";
import { entryTotal, lineTagLabel, type JournalLineView } from "../mappers";

const isZero = (amount: string) => compareDecimals(amount, "0", MONEY_SCALE) === 0;

/** The lines of one entry with the two totals (they are equal: an entry always balances). */
export function EntryLines({
  lines,
  currency,
  tagNames,
}: {
  lines: readonly JournalLineView[];
  currency: string | null;
  /** Names for the place / org unit tags (by id), so a line reads "Gulshan shop · North". Without them the tag column is left out. */
  tagNames?: { places: Readonly<Record<string, string>>; orgUnits: Readonly<Record<string, string>> };
}) {
  const showTags = tagNames !== undefined && lines.some((line) => line.locationId || line.orgUnitId);
  return (
    <div className="overflow-x-auto rounded-lg border bg-card">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>Account</TableHead>
            <TableHead>Description</TableHead>
            {showTags && <TableHead>Place · org unit</TableHead>}
            <TableHead className="text-right">Debit</TableHead>
            <TableHead className="text-right">Credit</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {lines.map((line) => (
            <TableRow key={line.id}>
              <TableCell>
                <span className="font-mono text-xs">{line.accountCode}</span> {line.accountName}
              </TableCell>
              <TableCell className="text-sm text-muted-foreground">{line.description ?? "—"}</TableCell>
              {showTags && (
                <TableCell className="text-sm text-muted-foreground">
                  {lineTagLabel(line, tagNames)}
                </TableCell>
              )}
              <TableCell className="text-right">
                {!isZero(line.debit) ? <MoneyText amount={line.debit} currency={currency} /> : ""}
              </TableCell>
              <TableCell className="text-right">
                {!isZero(line.credit) ? <MoneyText amount={line.credit} currency={currency} /> : ""}
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
        <TableFooter>
          <TableRow>
            <TableCell colSpan={showTags ? 3 : 2} className="font-medium">
              Total
            </TableCell>
            <TableCell className="text-right font-semibold">
              <MoneyText amount={entryTotal(lines, "debit")} currency={currency} />
            </TableCell>
            <TableCell className="text-right font-semibold">
              <MoneyText amount={entryTotal(lines, "credit")} currency={currency} />
            </TableCell>
          </TableRow>
        </TableFooter>
      </Table>
    </div>
  );
}
