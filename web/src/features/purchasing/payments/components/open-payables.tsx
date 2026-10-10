import { BanknoteIcon } from "lucide-react";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { MoneyText } from "@/components/patterns/money-text";
import { buttonVariants } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { orgPath } from "@/lib/url/org-path";
import { PAID_DOCUMENT_LABELS, type PayableDocument } from "../mappers";

/** Step one of "Record payment" when no document was chosen yet: everything still owed, oldest first. */
export function OpenPayables({
  documents,
  orgSlug,
  currency,
  timeZone,
}: {
  documents: PayableDocument[];
  orgSlug: string;
  currency: string | null;
  timeZone: string | null;
}) {
  if (documents.length === 0) {
    return <EmptyState title="Nothing is waiting to be paid." />;
  }
  return (
    <div className="overflow-x-auto rounded-lg border bg-card">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>Document</TableHead>
            <TableHead>Supplier</TableHead>
            <TableHead>Dated</TableHead>
            <TableHead className="text-right">Still owed</TableHead>
            <TableHead className="w-36" />
          </TableRow>
        </TableHeader>
        <TableBody>
          {documents.map((document) => (
            <TableRow key={`${document.type}-${document.id}`}>
              <TableCell>
                <div className="font-mono text-xs">{document.number}</div>
                <div className="text-xs text-muted-foreground">{PAID_DOCUMENT_LABELS[document.type]}</div>
              </TableCell>
              <TableCell className="font-medium">{document.supplierName}</TableCell>
              <TableCell>
                <DateTimeText instant={document.occurredAt} timeZone={timeZone} />
              </TableCell>
              <TableCell className="text-right font-semibold">
                <MoneyText amount={document.outstanding} currency={currency} />
              </TableCell>
              <TableCell className="text-right">
                <Link
                  href={orgPath(
                    orgSlug,
                    `/purchasing/payments/new?documentType=${document.type}&documentId=${document.id}`,
                  )}
                  className={buttonVariants({ size: "sm" })}
                  aria-label={`Pay ${document.number}`}
                >
                  <BanknoteIcon data-icon="inline-start" />
                  Pay
                </Link>
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}
