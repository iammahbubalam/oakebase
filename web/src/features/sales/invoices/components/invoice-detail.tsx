import { BanknoteIcon } from "lucide-react";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { MoneyText } from "@/components/patterns/money-text";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { buttonVariants } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { formatQuantity } from "@/domain/quantity";
import { orgPath } from "@/lib/url/org-path";
import { isOwed } from "../../receipts/mappers";
import {
  SALES_PAYMENT_STATUS,
  salesInvoiceLineTotal,
  salesInvoiceTotal,
  type SalesInvoiceDetail,
} from "../mappers";

/** One sales invoice. The next step of the chain is the primary button: **Record receipt** while money is still owed. */
export function SalesInvoiceDetailView({
  invoice,
  orgSlug,
  currency,
  timeZone,
  orgUnitName = null,
  canReceive,
}: {
  invoice: SalesInvoiceDetail;
  orgSlug: string;
  currency: string | null;
  timeZone: string | null;
  /** The org unit responsible when it was recorded (stamped), by name; null when none or not readable. */
  orgUnitName?: string | null;
  canReceive: boolean;
}) {
  const showReceive = canReceive && isOwed({ outstanding: invoice.amountOutstanding });
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/sales/invoices")} className="hover:underline">
          Sales invoices
        </Link>
        <span aria-hidden> / </span>
        <span className="font-mono text-xs">{invoice.invoiceNo}</span>
      </nav>
      <PageHeader
        title={`Invoice ${invoice.invoiceNo}`}
        printable
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge {...SALES_PAYMENT_STATUS[invoice.paymentStatus]} />
            {showReceive && (
              <Link
                href={orgPath(orgSlug, `/sales/receipts/new?invoiceId=${invoice.id}`)}
                className={buttonVariants({ size: "sm" })}
              >
                <BanknoteIcon data-icon="inline-start" />
                Record receipt
              </Link>
            )}
          </div>
        }
      />
      <div className="space-y-6">
        <div className="grid gap-6 sm:grid-cols-2">
          <DetailSection title="Invoice">
            <DetailField label="Customer" value={invoice.customerName} />
            <DetailField label="Customer code" value={invoice.customerCode} mono />
            <DetailField label="Place" value={invoice.locationCode} />
            {orgUnitName && <DetailField label="Org unit" value={orgUnitName} />}
            <DetailField
              label="Dated"
              value={<DateTimeText instant={invoice.occurredAt} timeZone={timeZone} />}
            />
            <DetailField label="Memo" value={invoice.memo} />
          </DetailSection>
          <DetailSection title="Amounts">
            <DetailField
              label="Total"
              value={<MoneyText amount={salesInvoiceTotal(invoice.lines)} currency={currency} />}
            />
            <DetailField
              label="Outstanding"
              value={<MoneyText amount={invoice.amountOutstanding} currency={currency} />}
            />
          </DetailSection>
        </div>

        <div className="overflow-x-auto rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Product</TableHead>
                <TableHead className="text-right">Quantity</TableHead>
                <TableHead className="text-right">Unit price</TableHead>
                <TableHead className="text-right">Line total</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {invoice.lines.map((line) => (
                <TableRow key={line.id}>
                  <TableCell>
                    <div className="font-medium">{line.productName}</div>
                    <div className="font-mono text-xs text-muted-foreground">{line.productCode}</div>
                  </TableCell>
                  <TableCell className="text-right">{formatQuantity(line.quantity)}</TableCell>
                  <TableCell className="text-right">
                    <MoneyText amount={line.unitPrice} currency={currency} />
                  </TableCell>
                  <TableCell className="text-right font-semibold">
                    <MoneyText amount={salesInvoiceLineTotal(line)} currency={currency} />
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      </div>
    </>
  );
}
