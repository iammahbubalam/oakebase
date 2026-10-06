import { DetailSection, DetailField } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { INVOICE_PAYMENT_STATUS, type SupplierInvoiceDetail } from "../mappers";

export function SupplierInvoiceDetailView({ invoice }: { invoice: SupplierInvoiceDetail }) {
  const subtotalAmount = invoice.lines
    .reduce((sum, line) => sum + parseFloat(line.quantity) * parseFloat(line.unitCost), 0)
    .toFixed(4);

  const taxAmount = invoice.lines.reduce((sum, line) => sum + parseFloat(line.taxAmount), 0).toFixed(4);

  const totalAmount = (parseFloat(subtotalAmount) + parseFloat(taxAmount)).toFixed(4);

  return (
    <>
      <PageHeader
        title={`Invoice ${invoice.invoiceNo}`}
        actions={<StatusBadge {...INVOICE_PAYMENT_STATUS[invoice.paymentStatus]} />}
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
            <DetailField label="Subtotal" value={subtotalAmount} />
            <DetailField label="Tax" value={taxAmount} />
            <DetailField label="Total amount" value={totalAmount} />
            <DetailField label="Outstanding balance" value={invoice.amountOutstanding} />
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
                  <TableCell>{line.quantity}</TableCell>
                  <TableCell>{line.unitCost}</TableCell>
                  <TableCell>{line.taxRate}%</TableCell>
                  <TableCell>{line.taxAmount}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      </div>
    </>
  );
}
