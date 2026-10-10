import { TruckIcon } from "lucide-react";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { StatusBadge } from "@/components/patterns/status-badge";
import { buttonVariants } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { orgPath } from "@/lib/url/org-path";
import { SO_STATUS, type SalesOrderRow } from "../../orders/mappers";

/** Step one of "Deliver goods" when no order was chosen yet: the confirmed orders still waiting for goods. */
export function DeliverableOrders({
  orders,
  orgSlug,
  timeZone,
}: {
  orders: SalesOrderRow[];
  orgSlug: string;
  timeZone: string | null;
}) {
  if (orders.length === 0) {
    return (
      <EmptyState title="No orders are waiting to be delivered.">
        An order can be delivered once it is confirmed.{" "}
        <Link href={orgPath(orgSlug, "/sales/orders")} className="underline underline-offset-4">
          Go to sales orders
        </Link>
      </EmptyState>
    );
  }
  return (
    <div className="overflow-x-auto rounded-lg border bg-card">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>Order</TableHead>
            <TableHead>Customer</TableHead>
            <TableHead>Warehouse</TableHead>
            <TableHead>Ordered on</TableHead>
            <TableHead>Status</TableHead>
            <TableHead className="w-40" />
          </TableRow>
        </TableHeader>
        <TableBody>
          {orders.map((order) => (
            <TableRow key={order.id}>
              <TableCell className="font-mono text-xs">{order.orderNo}</TableCell>
              <TableCell className="font-medium">{order.customerName}</TableCell>
              <TableCell>{order.warehouseCode}</TableCell>
              <TableCell>
                <DateTimeText instant={order.occurredAt} timeZone={timeZone} />
              </TableCell>
              <TableCell>
                <StatusBadge {...SO_STATUS[order.status]} />
              </TableCell>
              <TableCell className="text-right">
                <Link
                  href={orgPath(orgSlug, `/sales/deliveries/new?salesOrderId=${order.id}`)}
                  className={buttonVariants({ size: "sm" })}
                  aria-label={`Deliver goods for ${order.orderNo}`}
                >
                  <TruckIcon data-icon="inline-start" />
                  Deliver goods
                </Link>
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}
