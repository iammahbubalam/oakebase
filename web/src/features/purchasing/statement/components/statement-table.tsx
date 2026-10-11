import { StatementTable } from "@/components/patterns/statement-table";
import type { SupplierStatementRow } from "../mappers";

export interface SupplierStatementTableProps {
  orgSlug: string;
  currency: string | null;
  timeZone: string | null;
  lines: SupplierStatementRow[];
}

export function SupplierStatementTable({ orgSlug, currency, timeZone, lines }: SupplierStatementTableProps) {
  return (
    <StatementTable
      rows={lines.map((line) => ({
        occurredAt: line.occurredAt,
        documentLabel: line.documentLabel,
        reference: line.reference,
        href: line.href(orgSlug),
        amount: line.amount,
        amountOutstanding: line.amountOutstanding,
        isSettlement: line.isSettlement,
        runningBalance: line.runningBalance,
      }))}
      currency={currency}
      timeZone={timeZone}
      emptyText="No statement transactions found for this period."
    />
  );
}
