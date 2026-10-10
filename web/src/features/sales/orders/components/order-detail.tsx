import { DateTimeText } from "@/components/patterns/datetime-text";
import { MoneyText } from "@/components/patterns/money-text";
import { formatQuantity } from "@/domain/quantity";
import { DetailSection, DetailField } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { SO_STATUS, salesOrderLineTotal, salesOrderTotal, type SalesOrderDetail } from "../mappers";
import { OrderCommands } from "./order-commands.client";

export function SalesOrderDetailView({
  order,
  organizationId,
  canConfirm,
  canManage,
  currency,
  timeZone,
}: {
  order: SalesOrderDetail;
  organizationId: string;
  canConfirm: boolean;
  canManage: boolean;
  currency: string | null;
  timeZone: string | null;
}) {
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
            <DetailField
              label="Order date"
              value={<DateTimeText instant={order.occurredAt} timeZone={timeZone} />}
            />
            {order.scheduledFor && <DetailField label="Scheduled for" value={order.scheduledFor} />}
            {order.memo && <DetailField label="Memo" value={order.memo} />}
          </DetailSection>

          <DetailSection title="Summary">
            <DetailField
              label="Total amount"
              value={<MoneyText amount={salesOrderTotal(order.lines)} currency={currency} />}
            />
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
              {order.lines.map((line) => {
                const lineSum = salesOrderLineTotal(line);
                return (
                  <TableRow key={line.id}>
                    <TableCell>{line.lineNo}</TableCell>
                    <TableCell className="font-medium">{line.productName}</TableCell>
                    <TableCell>{line.uomCode}</TableCell>
                    <TableCell className="text-right font-semibold">
                      {formatQuantity(line.orderedQuantity, line.uomCode)}
                    </TableCell>
                    <TableCell className="text-right">
                      {formatQuantity(line.deliveredQuantity, line.uomCode)}
                    </TableCell>
                    <TableCell className="text-right">
                      {line.unitPrice ? <MoneyText amount={line.unitPrice} currency={currency} /> : "—"}
                    </TableCell>
                    <TableCell className="text-right font-semibold">
                      {lineSum ? <MoneyText amount={lineSum} currency={currency} /> : "—"}
                    </TableCell>
                  </TableRow>
                );
              })}
            </TableBody>
          </Table>
        </div>
      </div>
    </>
  );
}
