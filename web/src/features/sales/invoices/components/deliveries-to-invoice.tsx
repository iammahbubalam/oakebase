import { ReceiptTextIcon } from "lucide-react";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { buttonVariants } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { orgPath } from "@/lib/url/org-path";
import type { DeliveryRow } from "../../deliveries/mappers";

/** Step one of "New sales invoice" when no delivery was chosen yet: which delivery is the invoice for? */
export function DeliveriesToInvoice({
  deliveries,
  orgSlug,
  timeZone,
}: {
  deliveries: DeliveryRow[];
  orgSlug: string;
  timeZone: string | null;
}) {
  if (deliveries.length === 0) {
    return (
      <EmptyState title="There are no deliveries to invoice yet.">
        An invoice is recorded against goods that were delivered.{" "}
        <Link href={orgPath(orgSlug, "/sales/deliveries/new")} className="underline underline-offset-4">
          Deliver goods
        </Link>
      </EmptyState>
    );
  }
  return (
    <div className="overflow-x-auto rounded-lg border bg-card">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>Delivery</TableHead>
            <TableHead>Customer</TableHead>
            <TableHead>Left on</TableHead>
            <TableHead className="text-right">Lines</TableHead>
            <TableHead className="w-44" />
          </TableRow>
        </TableHeader>
        <TableBody>
          {deliveries.map((delivery) => (
            <TableRow key={delivery.id}>
              <TableCell className="font-mono text-xs">{delivery.deliveryNo}</TableCell>
              <TableCell className="font-medium">{delivery.customerName}</TableCell>
              <TableCell>
                <DateTimeText instant={delivery.occurredAt} timeZone={timeZone} />
              </TableCell>
              <TableCell className="text-right">{delivery.itemCount}</TableCell>
              <TableCell className="text-right">
                <Link
                  href={orgPath(orgSlug, `/sales/invoices/new?deliveryId=${delivery.id}`)}
                  className={buttonVariants({ size: "sm" })}
                  aria-label={`Record an invoice for ${delivery.deliveryNo}`}
                >
                  <ReceiptTextIcon data-icon="inline-start" />
                  Record invoice
                </Link>
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}
