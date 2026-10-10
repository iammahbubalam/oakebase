import { DetailSection, DetailField } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { SO_STATUS, type SalesOrderDetail } from "../mappers";
import { OrderCommands } from "./order-commands.client";

export function SalesOrderDetailView({
  order,
  organizationId,
  canConfirm,
  canManage,
}: {
  order: SalesOrderDetail;
  organizationId: string;
  canConfirm: boolean;
  canManage: boolean;
}) {
  const totalAmount = order.lines
    .reduce((sum, line) => {
      const lineTotal = line.lineTotal
        ? parseFloat(line.lineTotal)
        : line.unitPrice
          ? parseFloat(line.orderedQuantity) * parseFloat(line.unitPrice)
          : 0;
      return sum + lineTotal;
    }, 0)
    .toFixed(4);

  return (
    <>
      <PageHeader
        title={`Sales Order ${order.orderNo}`}
        actions={
          <div className="flex gap-2">
            <OrderCommands
              organizationId={organizationId}
              order={order}
              canConfirm={canConfirm}
              canManage={canManage}
            />
            <StatusBadge {...SO_STATUS[order.status]} />
          </div>
        }
      />

      <div className="space-y-6">
        <div className="grid gap-6 sm:grid-cols-2">
          <DetailSection title="Order details">
            <DetailField label="Customer" value={order.customerName} />
            <DetailField label="Customer code" value={order.customerCode} mono />
            <DetailField label="Selling warehouse" value={order.warehouseCode} />
            <DetailField label="Branch" value={order.branchCode} />
            <DetailField label="Order date" value={order.occurredAt.slice(0, 10)} />
            {order.scheduledFor && <DetailField label="Scheduled for" value={order.scheduledFor} />}
            {order.memo && <DetailField label="Memo" value={order.memo} />}
          </DetailSection>

          <DetailSection title="Summary">
            <DetailField label="Total amount" value={totalAmount} />
            <DetailField label="Status" value={SO_STATUS[order.status].label} />
            <DetailField label="System ID" value={order.id} mono />
          </DetailSection>
        </div>

        <div className="rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Line #</TableHead>
                <TableHead>Product</TableHead>
                <TableHead>Unit</TableHead>
                <TableHead className="text-right">Ordered</TableHead>
                <TableHead className="text-right">Delivered</TableHead>
                <TableHead className="text-right">Unit Price</TableHead>
                <TableHead className="text-right">Line Total</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {order.lines.map((line) => (
                <TableRow key={line.id}>
                  <TableCell>{line.lineNo}</TableCell>
                  <TableCell className="font-medium">{line.productName}</TableCell>
                  <TableCell>{line.uomCode}</TableCell>
                  <TableCell className="text-right font-semibold">{line.orderedQuantity}</TableCell>
                  <TableCell className="text-right">{line.deliveredQuantity}</TableCell>
                  <TableCell className="text-right">{line.unitPrice ?? "—"}</TableCell>
                  <TableCell className="text-right font-semibold">{line.lineTotal ?? "—"}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      </div>
    </>
  );
}
