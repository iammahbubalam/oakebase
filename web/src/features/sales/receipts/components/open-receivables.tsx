import { BanknoteIcon } from "lucide-react";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { MoneyText } from "@/components/patterns/money-text";
import { buttonVariants } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { orgPath } from "@/lib/url/org-path";
import type { ReceivableInvoice } from "../mappers";

/** Step one of "Record receipt" when no invoice was chosen yet: every invoice still owed, oldest first. */
export function OpenReceivables({
  invoices,
  orgSlug,
  currency,
  timeZone,
}: {
  invoices: ReceivableInvoice[];
  orgSlug: string;
  currency: string | null;
  timeZone: string | null;
}) {
  if (invoices.length === 0) return <EmptyState title="Nothing is waiting to be received." />;
  return (
    <div className="overflow-x-auto rounded-lg border bg-card">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>Invoice</TableHead>
            <TableHead>Customer</TableHead>
            <TableHead>Dated</TableHead>
            <TableHead className="text-right">Still owed</TableHead>
            <TableHead className="w-44" />
          </TableRow>
        </TableHeader>
        <TableBody>
          {invoices.map((invoice) => (
            <TableRow key={invoice.id}>
              <TableCell className="font-mono text-xs">{invoice.invoiceNo}</TableCell>
              <TableCell className="font-medium">{invoice.customerName}</TableCell>
              <TableCell>
                <DateTimeText instant={invoice.occurredAt} timeZone={timeZone} />
              </TableCell>
              <TableCell className="text-right font-semibold">
                <MoneyText amount={invoice.outstanding} currency={currency} />
              </TableCell>
              <TableCell className="text-right">
                <Link
                  href={orgPath(orgSlug, `/sales/receipts/new?invoiceId=${invoice.id}`)}
                  className={buttonVariants({ size: "sm" })}
                  aria-label={`Receive money for ${invoice.invoiceNo}`}
                >
                  <BanknoteIcon data-icon="inline-start" />
                  Receive
                </Link>
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}
