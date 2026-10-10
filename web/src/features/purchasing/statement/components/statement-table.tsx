import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { MoneyText } from "@/components/patterns/money-text";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { compareDecimals, formatDecimal, parseDecimal, MONEY_SCALE } from "@/domain/decimal";
import type { SupplierStatementRow } from "../mappers";
import { StatementFiltersForm } from "./statement-filters.client";

export interface SupplierStatementTableProps {
  orgSlug: string;
  currency: string | null;
  timeZone: string | null;
  lines: SupplierStatementRow[];
}

function computeRowsWithBalance(lines: SupplierStatementRow[]) {
  let running = 0n;
  const result = [];
  for (const line of lines) {
    const isPayment = line.documentType === "PAYMENT" || line.documentType === "SUPPLIER_PAYMENT";
    const amountScaled = parseDecimal(line.amount, MONEY_SCALE);
    const delta = isPayment ? (amountScaled > 0n ? -amountScaled : amountScaled) : amountScaled;
    running += delta;
    result.push({
      ...line,
      runningBalance: formatDecimal(running, MONEY_SCALE),
    });
  }
  return result;
}

export function SupplierStatementTable({ orgSlug, currency, timeZone, lines }: SupplierStatementTableProps) {
  const rowsWithBalance = computeRowsWithBalance(lines);

  return (
    <div className="space-y-4">
      <div className="rounded-lg border bg-card p-4">
        <StatementFiltersForm />
      </div>

      <div className="rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Date</TableHead>
              <TableHead>Document Type</TableHead>
              <TableHead>Reference</TableHead>
              <TableHead className="text-right">Amount</TableHead>
              <TableHead className="text-right">Outstanding</TableHead>
              <TableHead className="text-right">Running Balance</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {rowsWithBalance.length === 0 ? (
              <TableRow>
                <TableCell colSpan={6} className="h-32 text-center text-muted-foreground">
                  No statement transactions found for this period.
                </TableCell>
              </TableRow>
            ) : (
              rowsWithBalance.map((row, idx) => {
                const href = row.href(orgSlug);
                const isDebit =
                  row.documentType === "PAYMENT" ||
                  row.documentType === "SUPPLIER_PAYMENT" ||
                  compareDecimals(row.amount, "0", MONEY_SCALE) < 0;

                return (
                  <TableRow key={`${row.documentId}-${idx}`}>
                    <TableCell>
                      <DateTimeText instant={row.occurredAt} timeZone={timeZone} />
                    </TableCell>
                    <TableCell>{row.documentLabel}</TableCell>
                    <TableCell className="font-mono text-xs">
                      {href ? (
                        <Link href={href} className="font-medium text-foreground hover:underline">
                          {row.reference}
                        </Link>
                      ) : (
                        row.reference
                      )}
                    </TableCell>
                    <TableCell className={`text-right font-medium ${isDebit ? "text-emerald-600" : ""}`}>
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
                );
              })
            )}
          </TableBody>
        </Table>
      </div>
    </div>
  );
}
