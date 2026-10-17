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
import type { InvoiceableReceipt } from "../mappers";
import { useCreateSupplierInvoice } from "../mutations";
import {
  INVOICE_ERROR_FIELDS,
  INVOICE_FORM_FIELDS,
  invoiceFormDefaults,
  invoiceFormSchema,
  invoiceFormTotal,
  invoiceLineAmount,
  toRecordSupplierInvoiceRequest,
  type SupplierInvoiceFormValues,
} from "../schemas";

/**
 * Record a supplier's invoice against a goods receipt. The receipt decides who the supplier is and what
 * can be billed, so nothing is typed twice: every line is pre-filled with what is still unbilled and the
 * receipt's cost. Adjust a quantity or cost to match the paper invoice, clear a line that is not on it.
 */
export function InvoiceForm({
  organizationId,
  orgSlug,
  timeZone,
  currency,
  receipt,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  currency: string | null;
  receipt: InvoiceableReceipt;
}) {
  const router = useRouter();
  const form = useForm<SupplierInvoiceFormValues>({
    resolver: zodResolver(invoiceFormSchema(receipt.lines.map((line) => line.quantity))),
    defaultValues: invoiceFormDefaults(receipt.lines, timeZone),
  });
  const rows = useWatch({ control: form.control, name: "lines" });
  const create = useCreateSupplierInvoice(organizationId);
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: (values) =>
      create.mutateAsync(toRecordSupplierInvoiceRequest(values, receipt, organizationId, timeZone)),
    fields: INVOICE_FORM_FIELDS,
    errorFields: INVOICE_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success("Supplier invoice recorded");
      router.push(orgPath(orgSlug, `/purchasing/invoices/${saved.id}`));
    },
  });
  const { errors } = form.formState;
  const linesError = errors.lines?.message ?? errors.lines?.root?.message;

  const fill = (mode: "all" | "none") =>
    receipt.lines.forEach((line, index) =>
      form.setValue(`lines.${index}.quantity`, mode === "all" ? trimDecimal(line.quantity) : "", {
        shouldDirty: true,
      }),
    );

  return (
    <form onSubmit={onSubmit} noValidate className="grid max-w-5xl gap-6">
      <FormError error={formError} messages={messages} />

      <section
        aria-labelledby="inv-details"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-2"
      >
        <div className="sm:col-span-2">
          <h2 id="inv-details" className="text-base font-semibold">
            Invoicing receipt{" "}
            <Link
              href={orgPath(orgSlug, `/purchasing/receipts/${receipt.id}`)}
              className="underline-offset-4 hover:underline"
            >
              {receipt.grnNo}
            </Link>
          </h2>
          <p className="text-sm text-muted-foreground">
            From {receipt.supplierName} · received into {receipt.locationCode}
          </p>
        </div>
        <FormField
          label="Supplier's invoice number"
          required
          description="The number printed on their invoice."
          error={errors.supplierInvoiceNo?.message}
        >
          {(field) => <Input {...field} autoFocus {...form.register("supplierInvoiceNo")} />}
        </FormField>
        <FormField label="Invoice date" required error={errors.invoiceDate?.message}>
          {(field) => <Input {...field} type="date" {...form.register("invoiceDate")} />}
        </FormField>
        <FormField
          label="Due date"
          description="Leave empty to use the supplier's payment terms."
          error={errors.dueDate?.message}
        >
          {(field) => <Input {...field} type="date" {...form.register("dueDate")} />}
        </FormField>
        <FormField label="Arrived on" required error={errors.occurredAt?.message}>
          {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
        </FormField>
        <FormField label="Memo" error={errors.memo?.message} className="grid gap-1.5 sm:col-span-2">
          {(field) => <Textarea {...field} rows={1} {...form.register("memo")} />}
        </FormField>
      </section>

      <section aria-labelledby="inv-lines" className="rounded-lg border bg-card p-4">
        <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
          <h2 id="inv-lines" className="text-base font-semibold">
            What is billed
          </h2>
          <div className="flex gap-2">
            <Button type="button" variant="outline" size="sm" onClick={() => fill("all")}>
              Bill everything received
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
          <span>Unit cost</span>
          <span className="text-right">Line total</span>
        </div>

        <ul className="grid gap-3">
          {receipt.lines.map((line, index) => {
            const rowErrors = errors.lines?.[index];
            const amount = rows?.[index] ? invoiceLineAmount(rows[index]) : null;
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
                    label="Unit cost"
                    labelClassName="md:sr-only"
                    error={rowErrors?.unitCost?.message}
                  >
                    {(field) => (
                      <Input
                        {...field}
                        inputMode="decimal"
                        className="text-right"
                        {...form.register(`lines.${index}.unitCost`)}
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
            <MoneyText amount={invoiceFormTotal(rows ?? [])} currency={currency} />
          </strong>
        </p>
      </section>

      <FormActions
        align="start"
        submitLabel="Record invoice"
        pending={create.isPending}
        cancelHref={orgPath(orgSlug, `/purchasing/receipts/${receipt.id}`)}
      />
    </form>
  );
}
