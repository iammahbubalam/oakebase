import { MoneyText } from "@/components/patterns/money-text";
import { formatQuantity } from "@/domain/quantity";
import { DetailSection, DetailField } from "@/components/patterns/detail-section";
import { BanknoteIcon } from "lucide-react";
import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import { orgPath } from "@/lib/url/org-path";
import { isOpen } from "../../payments/mappers";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { INVOICE_PAYMENT_STATUS, supplierInvoiceTotals, type SupplierInvoiceDetail } from "../mappers";

export function SupplierInvoiceDetailView({
  invoice,
  orgSlug,
  currency,
  canPay,
}: {
  invoice: SupplierInvoiceDetail;
  orgSlug: string;
  currency: string | null;
  canPay: boolean;
}) {
  const totals = supplierInvoiceTotals(invoice.lines);

  return (
    <>
      <PageHeader
        title={`Invoice ${invoice.invoiceNo}`}
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge {...INVOICE_PAYMENT_STATUS[invoice.paymentStatus]} />
            {canPay && isOpen({ outstanding: invoice.amountOutstanding }) && (
              <Link
                href={orgPath(
                  orgSlug,
                  `/purchasing/payments/new?documentType=SUPPLIER_INVOICE&documentId=${invoice.id}`,
                )}
                className={buttonVariants({ size: "sm" })}
              >
                <BanknoteIcon data-icon="inline-start" />
                Record payment
              </Link>
            )}
          </div>
        }
      />

      <div className="space-y-6">
        <div className="grid gap-6 sm:grid-cols-2">
          <DetailSection title="Invoice details">
            <DetailField label="Supplier" value={invoice.supplierName} />
            <DetailField label="Supplier invoice no" value={invoice.supplierInvoiceNo} mono />
            <DetailField label="Invoice date" value={invoice.invoiceDate} />
            <DetailField label="Due date" value={invoice.dueDate} />
            <DetailField label="Branch" value={invoice.branchCode} />
            {invoice.memo && <DetailField label="Memo" value={invoice.memo} />}
          </DetailSection>

          <DetailSection title="Amounts">
            <DetailField
              label="Subtotal"
              value={<MoneyText amount={totals.subtotal} currency={currency} />}
            />
            <DetailField label="Tax" value={<MoneyText amount={totals.tax} currency={currency} />} />
            <DetailField
              label="Total amount"
              value={<MoneyText amount={totals.total} currency={currency} />}
            />
            <DetailField
              label="Outstanding balance"
              value={<MoneyText amount={invoice.amountOutstanding} currency={currency} />}
            />
          </DetailSection>
        </div>

        <div className="rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Line #</TableHead>
                <TableHead>Product</TableHead>
                <TableHead>Quantity</TableHead>
                <TableHead>Unit Cost</TableHead>
                <TableHead>Tax Rate</TableHead>
                <TableHead>Tax Amount</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {invoice.lines.map((line) => (
                <TableRow key={line.id}>
                  <TableCell>{line.lineNo}</TableCell>
                  <TableCell className="font-medium">{line.productName}</TableCell>
                  <TableCell>{formatQuantity(line.quantity)}</TableCell>
                  <TableCell className="text-right">
                    <MoneyText amount={line.unitCost} currency={currency} />
                  </TableCell>
                  <TableCell>{line.taxRate}%</TableCell>
                  <TableCell className="text-right">
                    <MoneyText amount={line.taxAmount} currency={currency} />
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
