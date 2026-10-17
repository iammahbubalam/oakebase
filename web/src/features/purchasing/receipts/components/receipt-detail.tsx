import { ReceiptTextIcon } from "lucide-react";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { MoneyText } from "@/components/patterns/money-text";
import { formatQuantity } from "@/domain/quantity";
import { baseUnitCode, type BaseUnitCodes } from "@/domain/units";
import { DetailSection, DetailField } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { Badge } from "@/components/ui/badge";
import { buttonVariants } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { orgPath } from "@/lib/url/org-path";
import { canInvoiceStatus } from "../../invoices/mappers";
import { INVOICE_STATUS_LABELS } from "../../invoices/mappers";
import type { GoodsReceiptDetail, ReversalLink } from "../mappers";
import { ReverseReceiptButton } from "./receipt-actions.client";

export function GoodsReceiptDetailView({
  receipt,
  reversal,
  baseUnits,
  organizationId,
  orgSlug,
  canReceive,
  canInvoice,
  currency,
  timeZone,
  orgUnitName = null,
}: {
  receipt: GoodsReceiptDetail;
  reversal: ReversalLink;
  /** Base-unit codes: the quantities here are in the base unit, not the unit the order was entered in. */
  baseUnits: BaseUnitCodes;
  organizationId: string;
  orgSlug: string;
  canReceive: boolean;
  canInvoice: boolean;
  currency: string | null;
  timeZone: string | null;
  /** The org unit responsible when it was recorded (stamped), by name; null when none or not readable. */
  orgUnitName?: string | null;
}) {
  const isReversal = Boolean(receipt.reversalOfId);
  const isReversed = reversal.kind === "reversed";

  return (
    <>
      <PageHeader
        title={`Goods Receipt ${receipt.grnNo}`}
        printable
        actions={
          <div className="flex flex-wrap items-center gap-2">
            {canInvoice && !isReversal && !isReversed && canInvoiceStatus(receipt.invoiceStatus) && (
              <Link
                href={orgPath(orgSlug, `/purchasing/invoices/new?receiptId=${receipt.id}`)}
                className={buttonVariants({ size: "sm" })}
              >
                <ReceiptTextIcon data-icon="inline-start" />
                Record supplier invoice
              </Link>
            )}
            {canReceive && !isReversal && !isReversed && (
              <ReverseReceiptButton
                organizationId={organizationId}
                timeZone={timeZone}
                receiptId={receipt.id}
                grnNo={receipt.grnNo}
              />
            )}
            {isReversal ? (
              <Badge variant="outline" className="border-destructive/40 text-destructive">
                Reversal
              </Badge>
            ) : isReversed ? (
              <Badge variant="outline" className="border-destructive/40 text-destructive">
                Reversed
              </Badge>
            ) : (
              <Badge variant="secondary">Active</Badge>
            )}
          </div>
        }
      />

      <div className="space-y-6">
        <div className="grid gap-6 sm:grid-cols-2">
          <DetailSection title="Receipt summary">
            <DetailField label="Supplier" value={receipt.supplierName} />
            <DetailField label="GRN number" value={receipt.grnNo} mono />
            <DetailField label="Place" value={receipt.location.code} />
            {orgUnitName && <DetailField label="Org unit" value={orgUnitName} />}
            <DetailField
              label="Purchase order"
              value={
                <Link
                  href={orgPath(orgSlug, `/purchasing/orders/${receipt.purchaseOrderId}`)}
                  className="font-mono text-primary hover:underline"
                >
                  View PO
                </Link>
              }
            />
            <DetailField
              label="Occurred at"
              value={<DateTimeText instant={receipt.occurredAt} timeZone={timeZone} />}
            />
            {receipt.memo && <DetailField label="Memo" value={receipt.memo} />}
            <DetailField label="Supplier invoice" value={INVOICE_STATUS_LABELS[receipt.invoiceStatus]} />
          </DetailSection>

          <DetailSection title="Audit metadata">
            <DetailField label="System ID" value={receipt.id} mono />
            <DetailField
              label="Recorded at"
              value={<DateTimeText instant={receipt.createdAt} timeZone={timeZone} />}
            />
            {reversal.kind === "reversal" && (
              <DetailField
                label="Reverses"
                value={
                  <Link
                    className="underline"
                    href={orgPath(orgSlug, `/purchasing/receipts/${reversal.of.id}`)}
                  >
                    {reversal.of.grnNo}
                  </Link>
                }
              />
            )}
            {reversal.kind === "reversed" && (
              <DetailField
                label="Reversed by"
                value={
                  <Link
                    className="underline"
                    href={orgPath(orgSlug, `/purchasing/receipts/${reversal.by.id}`)}
                  >
                    {reversal.by.grnNo}
                  </Link>
                }
              />
            )}
          </DetailSection>
        </div>

        <div className="rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Line #</TableHead>
                <TableHead>Product</TableHead>
                <TableHead>Unit</TableHead>
                <TableHead>Quantity Received</TableHead>
                <TableHead>Unit Cost</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {receipt.lines.map((line) => (
                <TableRow key={line.id}>
                  <TableCell>{line.lineNo}</TableCell>
                  <TableCell className="font-medium">{line.productName}</TableCell>
                  <TableCell>{baseUnitCode(baseUnits, line.productId)}</TableCell>
                  <TableCell className="font-semibold">{formatQuantity(line.quantity)}</TableCell>
                  <TableCell className="text-right">
                    <MoneyText amount={line.unitCost} currency={currency} />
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
