import { DateTimeText } from "@/components/patterns/datetime-text";
import { MoneyText } from "@/components/patterns/money-text";
import { formatQuantity } from "@/domain/quantity";
import { baseUnitCode, type WithBaseUnits } from "@/domain/units";
import { DetailSection, DetailField } from "@/components/patterns/detail-section";
import { BanknoteIcon } from "lucide-react";
import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import { orgPath } from "@/lib/url/org-path";
import { isOpen } from "../../payments/mappers";
import { PageHeader } from "@/components/patterns/page-header";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { INVOICE_PAYMENT_STATUS } from "../../invoices/mappers";
import { directPurchaseLineTotal, directPurchaseTotal, type DirectPurchaseDetail } from "../mappers";

export function DirectPurchaseDetailView({
  directPurchase,
  orgSlug,
  currency,
  timeZone,
  orgUnitName = null,
  canPay,
}: {
  directPurchase: WithBaseUnits<DirectPurchaseDetail>;
  orgSlug: string;
  currency: string | null;
  timeZone: string | null;
  /** The org unit responsible when it was recorded (stamped), by name; null when none or not readable. */
  orgUnitName?: string | null;
  canPay: boolean;
}) {
  return (
    <>
      <PageHeader
        title={`Direct Purchase ${directPurchase.referenceNo}`}
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge {...INVOICE_PAYMENT_STATUS[directPurchase.paymentStatus]} />
            {canPay && isOpen({ outstanding: directPurchase.amountOutstanding }) && (
              <Link
                href={orgPath(
                  orgSlug,
                  `/purchasing/payments/new?documentType=DIRECT_PURCHASE&documentId=${directPurchase.id}`,
                )}
                className={buttonVariants({ size: "sm" })}
              >
                <BanknoteIcon data-icon="inline-start" />
                Record payment
              </Link>
            )}
          </div>
        }
      />

      <div className="space-y-6">
        <div className="grid gap-6 sm:grid-cols-2">
          <DetailSection title="Purchase summary">
            <DetailField label="Supplier" value={directPurchase.supplierName} />
            <DetailField label="Reference #" value={directPurchase.referenceNo} mono />
            <DetailField label="Place" value={directPurchase.location.code} />
            {orgUnitName && <DetailField label="Org unit" value={orgUnitName} />}
            <DetailField
              label="Occurred at"
              value={<DateTimeText instant={directPurchase.occurredAt} timeZone={timeZone} />}
            />
            {directPurchase.memo && <DetailField label="Memo" value={directPurchase.memo} />}
          </DetailSection>

          <DetailSection title="Settlement">
            <DetailField
              label="Total amount"
              value={<MoneyText amount={directPurchaseTotal(directPurchase.lines)} currency={currency} />}
            />
            <DetailField
              label="Outstanding balance"
              value={<MoneyText amount={directPurchase.amountOutstanding} currency={currency} />}
            />
            <DetailField
              label="Recorded at"
              value={<DateTimeText instant={directPurchase.createdAt} timeZone={timeZone} />}
            />
          </DetailSection>
        </div>

        <div className="rounded-lg border bg-card">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Line #</TableHead>
                <TableHead>Product</TableHead>
                <TableHead>Unit</TableHead>
                <TableHead>Quantity</TableHead>
                <TableHead>Unit Cost</TableHead>
                <TableHead>Total</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {directPurchase.lines.map((line) => (
                <TableRow key={line.id}>
                  <TableCell>{line.lineNo}</TableCell>
                  <TableCell className="font-medium">{line.productName}</TableCell>
                  <TableCell>{baseUnitCode(directPurchase.baseUnits, line.productId)}</TableCell>
                  <TableCell>
                    {formatQuantity(line.quantity, baseUnitCode(directPurchase.baseUnits, line.productId))}
                  </TableCell>
                  <TableCell className="text-right">
                    <MoneyText amount={line.unitCost} currency={currency} />
                  </TableCell>
                  <TableCell className="text-right font-semibold">
                    <MoneyText amount={directPurchaseLineTotal(line)} currency={currency} />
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
