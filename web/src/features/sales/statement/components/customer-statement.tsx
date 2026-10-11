import { StatementTable } from "@/components/patterns/statement-table";
import { toCustomerStatementRow, type CustomerStatementLine } from "../mappers";

/** A customer's statement; the balance is the backend's, counted from the first document (F-004). */
export function CustomerStatement({
  lines,
  orgSlug,
  currency,
  timeZone,
}: {
  lines: CustomerStatementLine[];
  orgSlug: string;
  currency: string | null;
  timeZone: string | null;
}) {
  return (
    <StatementTable
      rows={lines.map((line) => toCustomerStatementRow(line, orgSlug))}
      currency={currency}
      timeZone={timeZone}
      emptyText="No invoices or receipts for this customer in this period."
    />
  );
}
