"use client"; // form state, quick-fill buttons, live totals and submit

import { zodResolver } from "@hookform/resolvers/zod";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { MoneyText } from "@/components/patterns/money-text";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { trimDecimal } from "@/domain/decimal";
import { formatQuantity } from "@/domain/quantity";
import { orgPath } from "@/lib/url/org-path";
import type { InvoiceableDelivery } from "../mappers";
import { useRecordSalesInvoice } from "../mutations";
import {
  SALES_INVOICE_ERROR_FIELDS,
  SALES_INVOICE_FORM_FIELDS,
  salesInvoiceFormDefaults,
  salesInvoiceFormSchema,
  salesInvoiceFormTotal,
  salesInvoiceLineAmount,
  toRecordSalesInvoiceRequest,
  type SalesInvoiceFormValues,
} from "../schemas";

/**
 * Invoice a delivery. The delivery decides who the customer is and what can be billed, and the order
 * supplies the prices, so nothing is typed twice: every line is pre-filled with what is still unbilled at the
 * order's price. Adjust a quantity or price, clear a line that is not billed.
 */
export function SalesInvoiceForm({
  organizationId,
  orgSlug,
  timeZone,
  currency,
  delivery,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  currency: string | null;
  delivery: InvoiceableDelivery;
}) {
  const router = useRouter();
  const form = useForm<SalesInvoiceFormValues>({
    resolver: zodResolver(salesInvoiceFormSchema(delivery.lines.map((line) => line.quantity))),
    defaultValues: salesInvoiceFormDefaults(delivery.lines, timeZone),
  });
  const rows = useWatch({ control: form.control, name: "lines" });
  const record = useRecordSalesInvoice(organizationId);
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: (values) =>
      record.mutateAsync(toRecordSalesInvoiceRequest(values, delivery, organizationId, timeZone)),
    fields: SALES_INVOICE_FORM_FIELDS,
    errorFields: SALES_INVOICE_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success("Sales invoice recorded");
      router.push(orgPath(orgSlug, `/sales/invoices/${saved.id}`));
    },
  });
  const { errors } = form.formState;
  const linesError = errors.lines?.message ?? errors.lines?.root?.message;
  const deliveryPath = orgPath(orgSlug, `/sales/deliveries/${delivery.id}`);

  const fill = (mode: "all" | "none") =>
    delivery.lines.forEach((line, index) =>
      form.setValue(`lines.${index}.quantity`, mode === "all" ? trimDecimal(line.quantity) : "", {
        shouldDirty: true,
      }),
    );

  return (
    <form onSubmit={onSubmit} noValidate className="grid max-w-5xl gap-6">
      <FormError error={formError} messages={messages} />

      <section
        aria-labelledby="sinv-details"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-2"
      >
        <div className="sm:col-span-2">
          <h2 id="sinv-details" className="text-base font-semibold">
            Invoicing delivery{" "}
            <Link href={deliveryPath} className="underline-offset-4 hover:underline">
              {delivery.deliveryNo}
            </Link>
          </h2>
          <p className="text-sm text-muted-foreground">
            For {delivery.customerName} · from {delivery.locationCode}
          </p>
        </div>
        <FormField label="Dated" required error={errors.occurredAt?.message}>
          {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
        </FormField>
        <FormField label="Memo" error={errors.memo?.message}>
          {(field) => <Textarea {...field} rows={1} {...form.register("memo")} />}
        </FormField>
      </section>

      <section aria-labelledby="sinv-lines" className="rounded-lg border bg-card p-4">
        <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
          <h2 id="sinv-lines" className="text-base font-semibold">
            What is billed
          </h2>
          <div className="flex gap-2">
            <Button type="button" variant="outline" size="sm" onClick={() => fill("all")}>
              Bill everything delivered
            </Button>
            <Button type="button" variant="ghost" size="sm" onClick={() => fill("none")}>
              Clear quantities
            </Button>
          </div>
        </div>

        <div
          aria-hidden
          className="mb-1 hidden gap-3 px-1 text-xs font-medium text-muted-foreground md:grid md:grid-cols-[minmax(0,3fr)_6rem_8rem_8rem_8rem]"
        >
          <span>Product</span>
          <span className="text-right">Still unbilled</span>
          <span>Quantity billed</span>
          <span>Unit price</span>
          <span className="text-right">Line total</span>
        </div>

        <ul className="grid gap-3">
          {delivery.lines.map((line, index) => {
            const rowErrors = errors.lines?.[index];
            const amount = rows?.[index] ? salesInvoiceLineAmount(rows[index]) : null;
            return (
              <li key={line.id}>
                <fieldset className="grid gap-3 rounded-md border p-3 md:grid-cols-[minmax(0,3fr)_6rem_8rem_8rem_8rem] md:items-start">
                  <legend className="sr-only">{line.productName}</legend>
                  <div>
                    <div className="font-medium">{line.productName}</div>
                    <div className="font-mono text-xs text-muted-foreground">{line.productCode}</div>
                  </div>
                  <div className="flex items-baseline justify-between gap-2 text-sm md:block md:pt-1.5 md:text-right">
                    <span className="text-muted-foreground md:sr-only">Still unbilled</span>
                    <span>{formatQuantity(line.quantity, line.uomCode)}</span>
                  </div>
                  <FormField
                    label="Quantity billed"
                    labelClassName="md:sr-only"
                    error={rowErrors?.quantity?.message}
                    description={line.uomCode}
                  >
                    {(field) => (
                      <Input
                        {...field}
                        inputMode="decimal"
                        className="text-right"
                        {...form.register(`lines.${index}.quantity`)}
                      />
                    )}
                  </FormField>
                  <FormField
                    label="Unit price"
                    labelClassName="md:sr-only"
                    error={rowErrors?.unitPrice?.message}
                    description={line.uomCode ? `per ${line.uomCode}` : undefined}
                  >
                    {(field) => (
                      <Input
                        {...field}
                        inputMode="decimal"
                        className="text-right"
                        {...form.register(`lines.${index}.unitPrice`)}
                      />
                    )}
                  </FormField>
                  <div className="flex items-baseline justify-between gap-2 text-sm md:block md:pt-1.5 md:text-right">
                    <span className="text-muted-foreground md:sr-only">Line total</span>
                    <span className="font-medium">
                      {amount ? <MoneyText amount={amount} currency={currency} /> : "—"}
                    </span>
                  </div>
                </fieldset>
              </li>
            );
          })}
        </ul>

        {linesError && (
          <p role="alert" className="mt-2 text-xs text-destructive">
            {linesError}
          </p>
        )}

        <p className="mt-4 text-right text-sm">
          <span className="text-muted-foreground">Invoice total </span>
          <strong className="text-base">
            <MoneyText amount={salesInvoiceFormTotal(rows ?? [])} currency={currency} />
          </strong>
        </p>
      </section>

      <FormActions
        align="start"
        submitLabel="Record invoice"
        pending={record.isPending}
        cancelHref={deliveryPath}
      />
    </form>
  );
}
