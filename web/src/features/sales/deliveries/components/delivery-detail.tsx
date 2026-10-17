import { OpenInMaps } from "@/components/patterns/open-in-maps";
import { ReceiptTextIcon } from "lucide-react";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { Badge } from "@/components/ui/badge";
import { buttonVariants } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { formatQuantity } from "@/domain/quantity";
import { baseUnitCode, type BaseUnitCodes } from "@/domain/units";
import { orgPath } from "@/lib/url/org-path";
import { DELIVERY_INVOICE_STATUS_LABELS, canInvoiceDeliveryStatus } from "../../invoices/mappers";
import type { DeliveryDetail, ReversalLink } from "../mappers";
import { ReverseDeliveryButton } from "./reverse-delivery-button.client";

/** One delivery: what left, from where, for which order. A reversal is shown as such and cannot be reversed again. */
export function DeliveryDetailView({
  delivery,
  reversal,
  baseUnits,
  organizationId,
  orgSlug,
  timeZone,
  orgUnitName = null,
  canReverse,
  canInvoice,
}: {
  delivery: DeliveryDetail;
  reversal: ReversalLink;
  /** Base-unit codes: delivered quantities are in the base unit, not the unit the order was entered in. */
  baseUnits: BaseUnitCodes;
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  /** The org unit responsible when it was recorded (stamped), by name; null when none or not readable. */
  orgUnitName?: string | null;
  canReverse: boolean;
  canInvoice: boolean;
}) {
  const isReversal = Boolean(delivery.reversalOfId);
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/sales/deliveries")} className="hover:underline">
          Deliveries
        </Link>
        <span aria-hidden> / </span>
        <span className="font-mono text-xs">{delivery.deliveryNo}</span>
      </nav>
      <PageHeader
        title={`Delivery ${delivery.deliveryNo}`}
        printable
        actions={
          <div className="flex flex-wrap items-center gap-2">
            {isReversal ? (
              <Badge variant="outline" className="border-destructive/40 text-destructive">
                Reversal
              </Badge>
            ) : reversal.kind === "reversed" ? (
              <Badge variant="outline" className="border-destructive/40 text-destructive">
                Reversed
              </Badge>
            ) : (
              <Badge variant="secondary">Active</Badge>
            )}
            {canInvoice &&
              !isReversal &&
              reversal.kind === "none" &&
              canInvoiceDeliveryStatus(delivery.invoiceStatus) && (
                <Link
                  href={orgPath(orgSlug, `/sales/invoices/new?deliveryId=${delivery.id}`)}
                  className={buttonVariants({ size: "sm" })}
                >
                  <ReceiptTextIcon data-icon="inline-start" />
                  Record sales invoice
                </Link>
              )}
            {canReverse && !isReversal && reversal.kind === "none" && (
              <ReverseDeliveryButton
                organizationId={organizationId}
                deliveryId={delivery.id}
                deliveryNo={delivery.deliveryNo}
                timeZone={timeZone}
              />
            )}
          </div>
        }
      />
      <div className="space-y-6">
        <DetailSection title="Delivery">
          <DetailField label="Customer" value={delivery.customerName} />
          {delivery.deliveryPoint && (
            <DetailField label="Delivery location" value={<OpenInMaps point={delivery.deliveryPoint} />} />
          )}
          <DetailField
            label="Sales order"
            value={
              <Link
                href={orgPath(orgSlug, `/sales/orders/${delivery.salesOrderId}`)}
                className="underline-offset-4 hover:underline"
              >
                Open the order
              </Link>
            }
          />
          <DetailField label="Delivered from" value={delivery.locationCode} />
          {orgUnitName && <DetailField label="Org unit" value={orgUnitName} />}
          <DetailField
            label="Left on"
            value={<DateTimeText instant={delivery.occurredAt} timeZone={timeZone} />}
          />
          <DetailField
            label="Recorded at"
            value={<DateTimeText instant={delivery.createdAt} timeZone={timeZone} />}
          />
          <DetailField label="Memo" value={delivery.memo} />
          <DetailField label="Sales invoice" value={DELIVERY_INVOICE_STATUS_LABELS[delivery.invoiceStatus]} />
          {reversal.kind === "reversed" && (
            <DetailField
              label="Reversed by"
              value={
                <Link
                  href={orgPath(orgSlug, `/sales/deliveries/${reversal.by.id}`)}
                  className="underline-offset-4 hover:underline"
                >
                  {reversal.by.deliveryNo}
                </Link>
              }
            />
          )}
          {reversal.kind === "reversal" && (
            <DetailField
              label="Reverses"
              value={
                <Link
                  href={orgPath(orgSlug, `/sales/deliveries/${reversal.of.id}`)}
                  className="underline-offset-4 hover:underline"
                >
                  {reversal.of.deliveryNo}
                </Link>
              }
            />
          )}
        </DetailSection>

        <div className="overflow-x-auto rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Product</TableHead>
                <TableHead className="text-right">Quantity</TableHead>
                <TableHead>Batch</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {delivery.lines.map((line) => (
                <TableRow key={line.id}>
                  <TableCell>
                    <div className="font-medium">{line.productName}</div>
                    <div className="font-mono text-xs text-muted-foreground">{line.productCode}</div>
                  </TableCell>
                  <TableCell className="text-right font-semibold">
                    {formatQuantity(line.quantity, baseUnitCode(baseUnits, line.productId))}
                  </TableCell>
                  <TableCell className="font-mono text-xs text-muted-foreground">
                    {line.batchId ? line.batchId.slice(-8) : "—"}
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
