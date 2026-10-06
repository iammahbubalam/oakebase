import { DetailSection, DetailField } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { PO_STATUS, type PurchaseOrderDetail } from "../mappers";
import { OrderCommands } from "./order-commands.client";

export function PurchaseOrderDetail({
  order,
  organizationId,
}: {
  order: PurchaseOrderDetail;
  organizationId: string;
}) {
  const totalAmount = order.lines
    .reduce((sum, line) => sum + parseFloat(line.orderedQuantity) * parseFloat(line.unitCost), 0)
    .toFixed(4);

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
          <DetailField label="Order Date" value={order.occurredAt} />
          <DetailField label="Total Amount" value={totalAmount} />
        </DetailSection>


        <div className="rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Product</TableHead>
                <TableHead>Quantity</TableHead>
                <TableHead>Received</TableHead>
                <TableHead>Unit Cost</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {order.lines.map((line) => (
                <TableRow key={line.id}>
                  <TableCell className="font-medium">{line.productName}</TableCell>
                  <TableCell>{line.orderedQuantity}</TableCell>
                  <TableCell>{line.receivedQuantity}</TableCell>
                  <TableCell>{line.unitCost}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      </div>
    </>
  );
}
