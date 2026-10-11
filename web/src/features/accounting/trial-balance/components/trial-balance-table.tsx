import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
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
import { orgPath } from "@/lib/url/org-path";
import { trialBalanceTotals, type TrialBalanceRow } from "../mappers";

const TYPE_LABELS = {
  ASSET: "Asset",
  LIABILITY: "Liability",
  EQUITY: "Equity",
  INCOME: "Income",
  EXPENSE: "Expense",
} as const;

/** Debit and credit totals per account, and the grand totals — which must agree. Each account opens its journal. */
export function TrialBalanceTable({
  rows,
  orgSlug,
  currency,
}: {
  rows: TrialBalanceRow[];
  orgSlug: string;
  currency: string | null;
}) {
  if (rows.length === 0) {
    return (
      <EmptyState title="Nothing posted">
        No account has moved in this fiscal year up to this date.
      </EmptyState>
    );
  }
  const totals = trialBalanceTotals(rows);
  return (
    <div className="space-y-3">
      <p
        role="status"
        className={`text-sm font-medium ${totals.balanced ? "text-status-success-foreground" : "text-destructive"}`}
      >
        {totals.balanced
          ? "Debits equal credits."
          : "Debits and credits do NOT agree — this should never happen. Report it with the reference of this page."}
      </p>
      <div className="overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead className="w-28">Code</TableHead>
              <TableHead>Account</TableHead>
              <TableHead className="w-28">Type</TableHead>
              <TableHead className="text-right">Debit</TableHead>
              <TableHead className="text-right">Credit</TableHead>
              <TableHead className="text-right">Net</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {rows.map((row) => (
              <TableRow key={row.accountId}>
                <TableCell className="font-mono text-xs">{row.accountCode}</TableCell>
                <TableCell>
                  <Link
                    className="underline-offset-4 hover:underline"
                    href={orgPath(orgSlug, `/accounting/journal?accountId=${row.accountId}`)}
                  >
                    {row.accountName}
                  </Link>
                </TableCell>
                <TableCell className="text-sm text-muted-foreground">
                  {TYPE_LABELS[row.accountType]}
                </TableCell>
                <TableCell className="text-right">
                  <MoneyText amount={row.debitTotal} currency={currency} />
                </TableCell>
                <TableCell className="text-right">
                  <MoneyText amount={row.creditTotal} currency={currency} />
                </TableCell>
                <TableCell className="text-right">
                  <MoneyText amount={row.net} currency={currency} />
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
          <TableFooter>
            <TableRow>
              <TableCell colSpan={3} className="font-medium">
                Total
              </TableCell>
              <TableCell className="text-right font-semibold">
                <MoneyText amount={totals.debit} currency={currency} />
              </TableCell>
              <TableCell className="text-right font-semibold">
                <MoneyText amount={totals.credit} currency={currency} />
              </TableCell>
              <TableCell />
            </TableRow>
          </TableFooter>
        </Table>
      </div>
    </div>
  );
}
