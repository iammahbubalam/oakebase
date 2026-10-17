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
import { RECEIPT_METHOD_LABELS, type ReceivableInvoice } from "../mappers";
import { useRecordCustomerReceipt } from "../mutations";
import {
  CUSTOMER_RECEIPT_ERROR_FIELDS,
  CUSTOMER_RECEIPT_FORM_FIELDS,
  RECEIPT_METHODS,
  customerReceiptFormDefaults,
  customerReceiptFormSchema,
  toRecordCustomerReceiptRequest,
  type CustomerReceiptFormValues,
} from "../schemas";

/**
 * Record money a customer paid against one invoice. The invoice decides the customer and place and what is
 * owed, so the amount starts as the whole outstanding balance: receiving in full is one click on *Record
 * receipt*; lower it for a part payment. It can never exceed what is owed.
 */
export function CustomerReceiptForm({
  organizationId,
  orgSlug,
  timeZone,
  currency,
  invoice,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  currency: string | null;
  invoice: ReceivableInvoice;
}) {
  const router = useRouter();
  const form = useForm<CustomerReceiptFormValues>({
    resolver: zodResolver(customerReceiptFormSchema(invoice.outstanding)),
    defaultValues: customerReceiptFormDefaults(invoice.outstanding, timeZone),
  });
  const record = useRecordCustomerReceipt(organizationId);
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: (values) =>
      record.mutateAsync(toRecordCustomerReceiptRequest(values, invoice, organizationId, timeZone)),
    fields: CUSTOMER_RECEIPT_FORM_FIELDS,
    errorFields: CUSTOMER_RECEIPT_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success("Receipt recorded");
      router.push(orgPath(orgSlug, `/sales/receipts/${saved.id}`));
    },
  });
  const { errors } = form.formState;
  const invoicePath = orgPath(orgSlug, `/sales/invoices/${invoice.id}`);

  return (
    <form onSubmit={onSubmit} noValidate className="grid max-w-3xl gap-6">
      <FormError error={formError} messages={messages} />

      <section aria-labelledby="rcpt-invoice" className="rounded-lg border bg-card p-4">
        <h2 id="rcpt-invoice" className="text-base font-semibold">
          Receiving for invoice{" "}
          <Link href={invoicePath} className="underline-offset-4 hover:underline">
            {invoice.invoiceNo}
          </Link>
        </h2>
        <p className="text-sm text-muted-foreground">
          {invoice.customerName} · dated <DateTimeText instant={invoice.occurredAt} timeZone={timeZone} />
        </p>
        <p className="mt-2 text-sm">
          <span className="text-muted-foreground">Still owed </span>
          <strong className="text-base">
            <MoneyText amount={invoice.outstanding} currency={currency} />
          </strong>
        </p>
      </section>

      <section
        aria-labelledby="rcpt-details"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-2"
      >
        <h2 id="rcpt-details" className="text-base font-semibold sm:col-span-2">
          Receipt
        </h2>
        <FormField label="Amount received" required error={errors.amount?.message}>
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
                  form.setValue("amount", trimDecimal(invoice.outstanding), { shouldDirty: true })
                }
              >
                Receive in full
              </Button>
            </div>
          )}
        </FormField>
        <FormField label="Method" required error={errors.paymentMethod?.message}>
          {(field) => (
            <Select {...field} {...form.register("paymentMethod")}>
              {RECEIPT_METHODS.map((method) => (
                <option key={method} value={method}>
                  {RECEIPT_METHOD_LABELS[method]}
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
        <FormField label="Received on" required error={errors.occurredAt?.message}>
          {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
        </FormField>
        <FormField label="Memo" error={errors.memo?.message} className="grid gap-1.5 sm:col-span-2">
          {(field) => <Textarea {...field} rows={1} {...form.register("memo")} />}
        </FormField>
      </section>

      <FormActions
        align="start"
        submitLabel="Record receipt"
        pending={record.isPending}
        cancelHref={invoicePath}
      />
    </form>
  );
}
