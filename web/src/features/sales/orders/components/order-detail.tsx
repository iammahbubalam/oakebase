import { TruckIcon } from "lucide-react";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { MoneyText } from "@/components/patterns/money-text";
import { OpenInMaps } from "@/components/patterns/open-in-maps";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { buttonVariants } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { formatCalendarDate } from "@/domain/datetime";
import { formatQuantity } from "@/domain/quantity";
import { orgPath } from "@/lib/url/org-path";
import { canDeliverStatus, unpricedLineNumbers } from "../commands";
import {
  SO_STATUS,
  salesOrderLineTotal,
  salesOrderLineUnits,
  salesOrderTotal,
  type SalesOrderDetail,
} from "../mappers";
import type { WithBaseUnits } from "@/domain/units";
import { OrderCommands } from "./order-commands.client";
import { PriceLineButton } from "./price-line-button.client";

/**
 * One sales order. A draft says what is still needed before it can be confirmed (a price on every
 * line); the user who may sell from its place can set prices here. Confirm/Cancel/Close come from
 * the status table and the user's rights.
 */
export function SalesOrderDetailView({
  order,
  organizationId,
  orgSlug,
  canConfirm,
  canManage,
  currency,
  timeZone,
  orgUnitName = null,
}: {
  order: WithBaseUnits<SalesOrderDetail>;
  organizationId: string;
  orgSlug: string;
  canConfirm: boolean;
  canManage: boolean;
  currency: string | null;
  timeZone: string | null;
  /** The org unit responsible when it was recorded (stamped), by name; null when none or not readable. */
  orgUnitName?: string | null;
}) {
  const isDraft = order.status === "DRAFT";
  const unpriced = unpricedLineNumbers(order.lines);
  const canPrice = isDraft && canConfirm;
  const showDeliver = canConfirm && canDeliverStatus(order.status);

  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/sales/orders")} className="hover:underline">
          Sales orders
        </Link>
        <span aria-hidden> / </span>
        <span className="font-mono text-xs">{order.orderNo}</span>
      </nav>
      <PageHeader
        title={`Sales order ${order.orderNo}`}
        printable
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge {...SO_STATUS[order.status]} />
            {showDeliver && (
              <Link
                href={orgPath(orgSlug, `/sales/deliveries/new?salesOrderId=${order.id}`)}
                className={buttonVariants({ size: "sm" })}
              >
                <TruckIcon data-icon="inline-start" />
                Deliver goods
              </Link>
            )}
            <OrderCommands
              organizationId={organizationId}
              order={order}
              canConfirm={canConfirm}
              canManage={canManage}
              unpricedLines={unpriced}
            />
          </div>
        }
      />
      {isDraft && (
        <p
          role="status"
          className="mb-4 rounded-lg bg-status-info px-4 py-3 text-sm text-status-info-foreground"
        >
          {unpriced.length > 0
            ? `Set a price on ${unpriced.length === 1 ? `line ${unpriced[0]}` : `lines ${unpriced.join(", ")}`} before confirming.`
            : "This order is a draft. Confirm it to check the customer's credit and reserve the stock."}
        </p>
      )}

      <div className="space-y-6">
        <div className="grid gap-6 sm:grid-cols-2">
          <DetailSection title="Order details">
            <DetailField label="Customer" value={order.customerName} />
            {order.deliveryPoint && (
              <DetailField label="Delivery location" value={<OpenInMaps point={order.deliveryPoint} />} />
            )}
            <DetailField label="Customer code" value={order.customerCode} mono />
            <DetailField label="Sold from" value={order.locationCode} />
            {orgUnitName && <DetailField label="Org unit" value={orgUnitName} />}
            <DetailField
              label="Order date"
              value={<DateTimeText instant={order.occurredAt} timeZone={timeZone} />}
            />
            {order.scheduledFor && (
              <DetailField label="Delivery day" value={formatCalendarDate(order.scheduledFor)} />
            )}
            <DetailField label="Memo" value={order.memo} />
          </DetailSection>

          <DetailSection title="Summary">
            <DetailField
              label="Total amount"
              value={<MoneyText amount={salesOrderTotal(order.lines)} currency={currency} />}
            />
            <DetailField label="Status" value={SO_STATUS[order.status].label} />
            {(order.status === "PARTIALLY_DELIVERED" ||
              order.status === "DELIVERED" ||
              order.status === "CLOSED") && (
              <DetailField
                label="Deliveries"
                value={
                  <Link
                    href={orgPath(orgSlug, `/sales/deliveries?salesOrderId=${order.id}`)}
                    className="underline-offset-4 hover:underline"
                  >
                    View this order&apos;s deliveries
                  </Link>
                }
              />
            )}
          </DetailSection>
        </div>

        <div className="overflow-x-auto rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Product</TableHead>
                <TableHead className="text-right">Ordered</TableHead>
                <TableHead className="text-right">Delivered</TableHead>
                <TableHead className="text-right">Unit price</TableHead>
                <TableHead className="text-right">Line total</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {order.lines.map((line) => {
                const lineSum = salesOrderLineTotal(line);
                const units = salesOrderLineUnits(line, order.baseUnits);
                return (
                  <TableRow key={line.id}>
                    <TableCell>
                      <div className="font-medium">{line.productName}</div>
                      <div className="font-mono text-xs text-muted-foreground">
                        {line.lineNo} · {line.productCode}
                      </div>
                    </TableCell>
                    <TableCell className="text-right font-semibold">
                      {formatQuantity(units.enteredQuantity, units.enteredUnit)}
                      {units.baseQuantity && (
                        <div className="text-xs font-normal text-muted-foreground">
                          = {formatQuantity(units.baseQuantity, units.baseUnit)}
                        </div>
                      )}
                    </TableCell>
                    <TableCell className="text-right">
                      {formatQuantity(units.deliveredQuantity, units.baseUnit)}
                    </TableCell>
                    <TableCell className="text-right">
                      <span className="inline-flex items-center justify-end gap-2">
                        {units.enteredUnitPrice ? (
                          <span>
                            <MoneyText amount={units.enteredUnitPrice} currency={currency} />
                            {units.baseQuantity && (
                              <span className="text-xs text-muted-foreground"> / {units.enteredUnit}</span>
                            )}
                          </span>
                        ) : (
                          "—"
                        )}
                        {canPrice && (
                          <PriceLineButton
                            organizationId={organizationId}
                            orderId={order.id}
                            line={{
                              id: line.id,
                              lineNo: line.lineNo,
                              productName: line.productName,
                              unitPrice: line.unitPrice ?? null,
                            }}
                          />
                        )}
                      </span>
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
