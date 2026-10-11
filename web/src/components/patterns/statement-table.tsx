import Link from "next/link";
import type { Route } from "next";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { MoneyText } from "@/components/patterns/money-text";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";

export type StatementRow = {
  occurredAt: string;
  documentLabel: string;
  reference: string;
  href: Route | null;
  amount: string;
  /** What is still unpaid on an invoice-type row; `null` on settlements. */
  amountOutstanding: string | null;
  /** A payment or receipt: it reduces what the party owes. */
  isSettlement: boolean;
  /** The balance after this row, counted by the backend over the whole history (F-004): positive = the party owes us / we owe them. */
  runningBalance: string;
};

/**
 * A supplier's or customer's statement: documents and settlements in date order, each with what is still unpaid and the
 * running balance. The balance comes from the backend and is counted from the first document whatever date range is
 * shown, so it is right with a start date too (it used to be hidden then: F-004).
 */
export function StatementTable({
  rows,
  currency,
  timeZone,
  emptyText,
}: {
  rows: readonly StatementRow[];
  currency: string | null;
  timeZone: string | null;
  emptyText: string;
}) {
  const columns = 6;
  return (
    <div className="space-y-2">
      <div className="overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Date</TableHead>
              <TableHead>Document</TableHead>
              <TableHead>Reference</TableHead>
              <TableHead className="text-right">Amount</TableHead>
              <TableHead className="text-right">Still unpaid</TableHead>
              <TableHead className="text-right">Balance</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {rows.length === 0 ? (
              <TableRow>
                <TableCell colSpan={columns} className="h-32 text-center text-muted-foreground">
                  {emptyText}
                </TableCell>
              </TableRow>
            ) : (
              rows.map((row, index) => (
                <TableRow key={`${row.reference}-${index}`}>
                  <TableCell>
                    <DateTimeText instant={row.occurredAt} timeZone={timeZone} />
                  </TableCell>
                  <TableCell>{row.documentLabel}</TableCell>
                  <TableCell className="font-mono text-xs">
                    {row.href ? (
                      <Link href={row.href} className="font-medium text-foreground hover:underline">
                        {row.reference}
                      </Link>
                    ) : (
                      row.reference
                    )}
                  </TableCell>
                  <TableCell
                    className={`text-right font-medium ${row.isSettlement ? "text-emerald-600" : ""}`}
                  >
                    <MoneyText amount={row.amount} currency={currency} />
                  </TableCell>
                  <TableCell className="text-right text-muted-foreground">
                    {row.amountOutstanding ? (
                      <MoneyText amount={row.amountOutstanding} currency={currency} />
                    ) : (
                      "—"
                    )}
                  </TableCell>
                  <TableCell className="text-right font-semibold">
                    <MoneyText amount={row.runningBalance} currency={currency} />
                  </TableCell>
                </TableRow>
              ))
            )}
          </TableBody>
        </Table>
      </div>
    </div>
  );
}
