import { DateTimeText } from "@/components/patterns/datetime-text";
import { MoneyText } from "@/components/patterns/money-text";
import { formatQuantity } from "@/domain/quantity";
import { DetailSection, DetailField } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { INVOICE_PAYMENT_STATUS } from "../../invoices/mappers";
import { directPurchaseLineTotal, directPurchaseTotal, type DirectPurchaseDetail } from "../mappers";

export function DirectPurchaseDetailView({
  directPurchase,
  currency,
  timeZone,
}: {
  directPurchase: DirectPurchaseDetail;
  currency: string | null;
  timeZone: string | null;
}) {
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
            <DetailField
              label="Occurred at"
              value={<DateTimeText instant={directPurchase.occurredAt} timeZone={timeZone} />}
            />
            {directPurchase.memo && <DetailField label="Memo" value={directPurchase.memo} />}
          </DetailSection>

          <DetailSection title="Settlement">
            <DetailField
              label="Total amount"
              value={<MoneyText amount={directPurchaseTotal(directPurchase.lines)} currency={currency} />}
            />
            <DetailField
              label="Outstanding balance"
              value={<MoneyText amount={directPurchase.amountOutstanding} currency={currency} />}
            />
            <DetailField
              label="Recorded at"
              value={<DateTimeText instant={directPurchase.createdAt} timeZone={timeZone} />}
            />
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
                  <TableCell>{formatQuantity(line.quantity, line.uomCode)}</TableCell>
                  <TableCell className="text-right">
                    <MoneyText amount={line.unitCost} currency={currency} />
                  </TableCell>
                  <TableCell className="text-right font-semibold">
                    <MoneyText amount={directPurchaseLineTotal(line)} currency={currency} />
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
