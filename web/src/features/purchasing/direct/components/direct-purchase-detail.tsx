import { DetailSection, DetailField } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { INVOICE_PAYMENT_STATUS } from "../../invoices/mappers";
import type { DirectPurchaseDetail } from "../mappers";

export function DirectPurchaseDetailView({ directPurchase }: { directPurchase: DirectPurchaseDetail }) {
  const totalAmount = directPurchase.lines
    .reduce((sum, line) => sum + parseFloat(line.quantity) * parseFloat(line.unitCost), 0)
    .toFixed(4);

  return (
    <>
      <PageHeader
        title={`Direct Purchase ${directPurchase.referenceNo}`}
        actions={<StatusBadge {...INVOICE_PAYMENT_STATUS[directPurchase.paymentStatus]} />}
      />

      <div className="space-y-6">
        <div className="grid gap-6 sm:grid-cols-2">
          <DetailSection title="Purchase summary">
            <DetailField label="Supplier" value={directPurchase.supplierName} />
            <DetailField label="Reference #" value={directPurchase.referenceNo} mono />
            <DetailField label="Branch" value={directPurchase.branchCode} />
            <DetailField label="Warehouse" value={directPurchase.warehouseCode} />
            <DetailField label="Occurred at" value={directPurchase.occurredAt} />
            {directPurchase.memo && <DetailField label="Memo" value={directPurchase.memo} />}
          </DetailSection>

          <DetailSection title="Settlement">
            <DetailField label="Total amount" value={totalAmount} />
            <DetailField label="Outstanding balance" value={directPurchase.amountOutstanding} />
            <DetailField label="Recorded at" value={directPurchase.createdAt} />
          </DetailSection>
        </div>

        <div className="rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Line #</TableHead>
                <TableHead>Product</TableHead>
                <TableHead>Unit</TableHead>
                <TableHead>Quantity</TableHead>
                <TableHead>Unit Cost</TableHead>
                <TableHead>Total</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {directPurchase.lines.map((line) => (
                <TableRow key={line.id}>
                  <TableCell>{line.lineNo}</TableCell>
                  <TableCell className="font-medium">{line.productName}</TableCell>
                  <TableCell>{line.uomCode}</TableCell>
                  <TableCell>{line.quantity}</TableCell>
                  <TableCell>{line.unitCost}</TableCell>
                  <TableCell className="font-semibold">
                    {(parseFloat(line.quantity) * parseFloat(line.unitCost)).toFixed(4)}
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
