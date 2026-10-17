import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { MoneyText } from "@/components/patterns/money-text";
import { PageHeader } from "@/components/patterns/page-header";
import { orgPath } from "@/lib/url/org-path";
import { RECEIPT_METHOD_LABELS, type CustomerReceiptDetail } from "../mappers";

/** One customer receipt: who paid, how much, which invoice it settled. */
export function CustomerReceiptDetailView({
  receipt,
  orgSlug,
  currency,
  timeZone,
  orgUnitName = null,
}: {
  receipt: CustomerReceiptDetail;
  orgSlug: string;
  currency: string | null;
  timeZone: string | null;
  /** The org unit responsible when it was recorded (stamped), by name; null when none or not readable. */
  orgUnitName?: string | null;
}) {
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/sales/receipts")} className="hover:underline">
          Customer receipts
        </Link>
        <span aria-hidden> / </span>
        <span className="font-mono text-xs">{receipt.receiptNo}</span>
      </nav>
      <PageHeader title={`Receipt ${receipt.receiptNo}`} printable />
      <DetailSection title="Receipt">
        <DetailField label="Customer" value={receipt.customerName} />
        <DetailField label="Amount" value={<MoneyText amount={receipt.amount} currency={currency} />} />
        <DetailField label="Method" value={RECEIPT_METHOD_LABELS[receipt.paymentMethod]} />
        <DetailField label="Reference" value={receipt.reference} mono />
        <DetailField
          label="Invoice"
          value={
            <Link
              href={orgPath(orgSlug, `/sales/invoices/${receipt.paidDocumentId}`)}
              className="underline-offset-4 hover:underline"
            >
              Open the invoice
            </Link>
          }
        />
        <DetailField label="Place" value={receipt.locationCode} />
        {orgUnitName && <DetailField label="Org unit" value={orgUnitName} />}
        <DetailField
          label="Received on"
          value={<DateTimeText instant={receipt.occurredAt} timeZone={timeZone} />}
        />
        <DetailField
          label="Recorded at"
          value={<DateTimeText instant={receipt.createdAt} timeZone={timeZone} />}
        />
        <DetailField label="Memo" value={receipt.memo} />
      </DetailSection>
    </>
  );
}
