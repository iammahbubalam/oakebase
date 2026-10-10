import { ReceiptTextIcon } from "lucide-react";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { buttonVariants } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { orgPath } from "@/lib/url/org-path";
import type { InvoiceableReceipt } from "../mappers";

/** Step one of "New supplier invoice" when no receipt was chosen yet: which delivery is the invoice for? */
export function ReceiptsToInvoice({
  receipts,
  orgSlug,
  timeZone,
}: {
  receipts: InvoiceableReceipt[];
  orgSlug: string;
  timeZone: string | null;
}) {
  if (receipts.length === 0) {
    return (
      <EmptyState title="There are no goods receipts to invoice yet.">
        An invoice is recorded against goods that were received.{" "}
        <Link href={orgPath(orgSlug, "/purchasing/receipts/new")} className="underline underline-offset-4">
          Receive goods
        </Link>
      </EmptyState>
    );
  }
  return (
    <div className="overflow-x-auto rounded-lg border bg-card">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>Receipt</TableHead>
            <TableHead>Supplier</TableHead>
            <TableHead>Received on</TableHead>
            <TableHead className="text-right">Lines</TableHead>
            <TableHead className="w-44" />
          </TableRow>
        </TableHeader>
        <TableBody>
          {receipts.map((receipt) => (
            <TableRow key={receipt.id}>
              <TableCell className="font-mono text-xs">{receipt.grnNo}</TableCell>
              <TableCell className="font-medium">{receipt.supplierName}</TableCell>
              <TableCell>
                <DateTimeText instant={receipt.occurredAt} timeZone={timeZone} />
              </TableCell>
              <TableCell className="text-right">{receipt.lines.length}</TableCell>
              <TableCell className="text-right">
                <Link
                  href={orgPath(orgSlug, `/purchasing/invoices/new?receiptId=${receipt.id}`)}
                  className={buttonVariants({ size: "sm" })}
                  aria-label={`Record an invoice for ${receipt.grnNo}`}
                >
                  <ReceiptTextIcon data-icon="inline-start" />
                  Record invoice
                </Link>
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}
