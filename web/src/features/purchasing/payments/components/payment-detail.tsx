import { DateTimeText } from "@/components/patterns/datetime-text";
import { MoneyText } from "@/components/patterns/money-text";
import { DetailSection, DetailField } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { PAID_DOCUMENT_LABELS, PAYMENT_METHOD_LABELS, type SupplierPaymentDetail } from "../mappers";

export function SupplierPaymentDetailView({
  payment,
  currency,
  timeZone,
}: {
  payment: SupplierPaymentDetail;
  currency: string | null;
  timeZone: string | null;
}) {
  return (
    <>
      <PageHeader title={`Payment ${payment.paymentNo}`} />

      <div className="space-y-6">
        <div className="grid gap-6 sm:grid-cols-2">
          <DetailSection title="Payment details">
            <DetailField label="Supplier" value={payment.supplierName} />
            <DetailField label="Payment number" value={payment.paymentNo} mono />
            <DetailField
              label="Payment method"
              value={PAYMENT_METHOD_LABELS[payment.paymentMethod] ?? payment.paymentMethod}
            />
            <DetailField label="Reference / TXN" value={payment.reference ?? "None"} />
            <DetailField
              label="Occurred at"
              value={<DateTimeText instant={payment.occurredAt} timeZone={timeZone} />}
            />
            {payment.memo && <DetailField label="Memo" value={payment.memo} />}
          </DetailSection>

          <DetailSection title="Settlement & allocation">
            <DetailField
              label="Payment amount"
              value={<MoneyText amount={payment.amount} currency={currency} />}
            />
            <DetailField
              label="Paid document type"
              value={
                payment.paidDocumentType
                  ? (PAID_DOCUMENT_LABELS[payment.paidDocumentType] ?? payment.paidDocumentType)
                  : "—"
              }
            />
            <DetailField label="Paid document ID" value={payment.paidDocumentId ?? "—"} mono />
            <DetailField
              label="Recorded at"
              value={<DateTimeText instant={payment.createdAt} timeZone={timeZone} />}
            />
          </DetailSection>
        </div>
      </div>
    </>
  );
}
