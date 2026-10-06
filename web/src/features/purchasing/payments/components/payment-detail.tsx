import { DetailSection, DetailField } from "@/components/patterns/detail-section";
import { PageHeader } from "@/components/patterns/page-header";
import { PAID_DOCUMENT_LABELS, PAYMENT_METHOD_LABELS, type SupplierPaymentDetail } from "../mappers";

export function SupplierPaymentDetailView({ payment }: { payment: SupplierPaymentDetail }) {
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
            <DetailField label="Branch" value={payment.branchCode} />
            <DetailField label="Occurred at" value={payment.occurredAt} />
            {payment.memo && <DetailField label="Memo" value={payment.memo} />}
          </DetailSection>

          <DetailSection title="Settlement & allocation">
            <DetailField label="Payment amount" value={payment.amount} />
            <DetailField
              label="Paid document type"
              value={PAID_DOCUMENT_LABELS[payment.paidDocumentType] ?? payment.paidDocumentType}
            />
            <DetailField label="Paid document ID" value={payment.paidDocumentId} mono />
            <DetailField label="Recorded at" value={payment.createdAt} />
          </DetailSection>
        </div>
      </div>
    </>
  );
}
