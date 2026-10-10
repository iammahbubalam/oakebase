import { PackageCheckIcon } from "lucide-react";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { StatusBadge } from "@/components/patterns/status-badge";
import { buttonVariants } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { orgPath } from "@/lib/url/org-path";
import { PO_STATUS, type PurchaseOrderRow } from "../../orders/mappers";

/** Step one of "Receive goods" when no order was chosen yet: the orders still waiting for goods. */
export function ReceivableOrders({
  orders,
  orgSlug,
  timeZone,
}: {
  orders: PurchaseOrderRow[];
  orgSlug: string;
  timeZone: string | null;
}) {
  if (orders.length === 0) {
    return (
      <EmptyState title="No orders are waiting for goods.">
        An order can be received once it is approved.{" "}
        <Link href={orgPath(orgSlug, "/purchasing/orders")} className="underline underline-offset-4">
          Go to purchase orders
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
            <TableHead>Supplier</TableHead>
            <TableHead>Ordered on</TableHead>
            <TableHead>Status</TableHead>
            <TableHead className="w-40" />
          </TableRow>
        </TableHeader>
        <TableBody>
          {orders.map((order) => (
            <TableRow key={order.id}>
              <TableCell className="font-mono text-xs">{order.code}</TableCell>
              <TableCell className="font-medium">{order.supplierName}</TableCell>
              <TableCell>
                <DateTimeText instant={order.orderDate} timeZone={timeZone} />
              </TableCell>
              <TableCell>
                <StatusBadge {...PO_STATUS[order.status]} />
              </TableCell>
              <TableCell className="text-right">
                <Link
                  href={orgPath(orgSlug, `/purchasing/receipts/new?purchaseOrderId=${order.id}`)}
                  className={buttonVariants({ size: "sm" })}
                  aria-label={`Receive goods for ${order.code}`}
                >
                  <PackageCheckIcon data-icon="inline-start" />
                  Receive goods
                </Link>
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}
