import { DateTimeText } from "@/components/patterns/datetime-text";
import { MoneyText } from "@/components/patterns/money-text";
import { formatQuantity } from "@/domain/quantity";
import { DetailSection, DetailField } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { PO_STATUS, purchaseOrderLineTotal, purchaseOrderTotal, type PurchaseOrderDetail } from "../mappers";
import { OrderCommands } from "./order-commands.client";

export function PurchaseOrderDetail({
  order,
  organizationId,
  currency,
  timeZone,
}: {
  order: PurchaseOrderDetail;
  organizationId: string;
  currency: string | null;
  timeZone: string | null;
}) {
  return (
    <>
      <PageHeader
        title={`PO ${order.poNo}`}
        actions={
          <div className="flex gap-2">
            <OrderCommands order={order} organizationId={organizationId} />
            <StatusBadge {...PO_STATUS[order.status]} />
          </div>
        }
      />
      <div className="space-y-6">
        <DetailSection title="Details">
          <DetailField label="Supplier" value={order.supplierName} />
          <DetailField
            label="Order Date"
            value={<DateTimeText instant={order.occurredAt} timeZone={timeZone} />}
          />
          <DetailField
            label="Total Amount"
            value={<MoneyText amount={purchaseOrderTotal(order.lines)} currency={currency} />}
          />
        </DetailSection>

        <div className="rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Product</TableHead>
                <TableHead>Quantity</TableHead>
                <TableHead>Received</TableHead>
                <TableHead className="text-right">Unit cost</TableHead>
                <TableHead className="text-right">Line total</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {order.lines.map((line) => (
                <TableRow key={line.id}>
                  <TableCell className="font-medium">{line.productName}</TableCell>
                  <TableCell>{formatQuantity(line.orderedQuantity, line.uomCode)}</TableCell>
                  <TableCell>{formatQuantity(line.receivedQuantity, line.uomCode)}</TableCell>
                  <TableCell className="text-right">
                    <MoneyText amount={line.unitCost} currency={currency} />
                  </TableCell>
                  <TableCell className="text-right font-semibold">
                    <MoneyText amount={purchaseOrderLineTotal(line)} currency={currency} />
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
