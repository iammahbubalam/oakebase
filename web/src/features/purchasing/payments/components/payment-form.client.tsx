"use client"; // form state, quick-fill and submit

import { zodResolver } from "@hookform/resolvers/zod";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { MoneyText } from "@/components/patterns/money-text";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { trimDecimal } from "@/domain/decimal";
import { orgPath } from "@/lib/url/org-path";
import { PAID_DOCUMENT_LABELS, PAYMENT_METHOD_LABELS, type PayableDocument } from "../mappers";
import { useCreateSupplierPayment } from "../mutations";
import {
  PAYMENT_ERROR_FIELDS,
  PAYMENT_FORM_FIELDS,
  PAYMENT_METHODS,
  paymentFormDefaults,
  supplierPaymentFormSchema,
  toRecordSupplierPaymentRequest,
  type SupplierPaymentFormValues,
} from "../schemas";

/**
 * Pay one supplier invoice or direct purchase. The document decides the supplier and what is
 * owed, so the amount starts as the whole outstanding balance: paying in full is one click on *Record
 * payment*; lower it to pay part. It can never exceed what is owed.
 */
export function PaymentForm({
  organizationId,
  orgSlug,
  timeZone,
  currency,
  document,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  currency: string | null;
  document: PayableDocument;
}) {
  const router = useRouter();
  const form = useForm<SupplierPaymentFormValues>({
    resolver: zodResolver(supplierPaymentFormSchema(document.outstanding)),
    defaultValues: paymentFormDefaults(document.outstanding, timeZone),
  });
  const create = useCreateSupplierPayment(organizationId);
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: (values) =>
      create.mutateAsync(toRecordSupplierPaymentRequest(values, document, organizationId, timeZone)),
    fields: PAYMENT_FORM_FIELDS,
    errorFields: PAYMENT_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success("Payment recorded");
      router.push(orgPath(orgSlug, `/purchasing/payments/${saved.id}`));
    },
  });
  const { errors } = form.formState;
  const documentPath = orgPath(
    orgSlug,
    document.type === "SUPPLIER_INVOICE"
      ? `/purchasing/invoices/${document.id}`
      : `/purchasing/direct/${document.id}`,
  );

  return (
    <form onSubmit={onSubmit} noValidate className="grid max-w-3xl gap-6">
      <FormError error={formError} messages={messages} />

      <section aria-labelledby="pay-document" className="rounded-lg border bg-card p-4">
        <h2 id="pay-document" className="text-base font-semibold">
          Paying {PAID_DOCUMENT_LABELS[document.type].toLowerCase()}{" "}
          <Link href={documentPath} className="underline-offset-4 hover:underline">
            {document.number}
          </Link>
        </h2>
        <p className="text-sm text-muted-foreground">
          {document.supplierName} · dated <DateTimeText instant={document.occurredAt} timeZone={timeZone} />
        </p>
        <p className="mt-2 text-sm">
          <span className="text-muted-foreground">Still owed </span>
          <strong className="text-base">
            <MoneyText amount={document.outstanding} currency={currency} />
          </strong>
        </p>
      </section>

      <section
        aria-labelledby="pay-details"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-2"
      >
        <h2 id="pay-details" className="text-base font-semibold sm:col-span-2">
          Payment
        </h2>
        <FormField label="Amount paid" required error={errors.amount?.message}>
          {(field) => (
            <div className="flex gap-2">
              <Input
                {...field}
                autoFocus
                inputMode="decimal"
                className="text-right"
                {...form.register("amount")}
              />
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() =>
                  form.setValue("amount", trimDecimal(document.outstanding), { shouldDirty: true })
                }
              >
                Pay in full
              </Button>
            </div>
          )}
        </FormField>
        <FormField label="Method" required error={errors.paymentMethod?.message}>
          {(field) => (
            <Select {...field} {...form.register("paymentMethod")}>
              {PAYMENT_METHODS.map((method) => (
                <option key={method} value={method}>
                  {PAYMENT_METHOD_LABELS[method]}
                </option>
              ))}
            </Select>
          )}
        </FormField>
        <FormField
          label="Reference"
          description="Transaction or cheque number."
          error={errors.reference?.message}
        >
          {(field) => <Input {...field} {...form.register("reference")} />}
        </FormField>
        <FormField label="Paid on" required error={errors.occurredAt?.message}>
          {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
        </FormField>
        <FormField label="Memo" error={errors.memo?.message} className="grid gap-1.5 sm:col-span-2">
          {(field) => <Textarea {...field} rows={1} {...form.register("memo")} />}
        </FormField>
      </section>

      <FormActions
        align="start"
        submitLabel="Record payment"
        pending={create.isPending}
        cancelHref={documentPath}
      />
    </form>
  );
}
