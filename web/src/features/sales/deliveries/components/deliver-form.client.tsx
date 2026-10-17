"use client"; // form state, quick-fill buttons, live value and submit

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
import type { DeliverableLine } from "../mappers";
import { useRecordDelivery } from "../mutations";
import {
  DELIVER_ERROR_FIELDS,
  DELIVER_FORM_FIELDS,
  deliverFormDefaults,
  deliverFormSchema,
  deliveryValue,
  toRecordDeliveryRequest,
  type DeliverFormValues,
} from "../schemas";

/**
 * Deliver goods against a confirmed order. Every line that still has something open is pre-filled with
 * exactly that quantity — the stock was reserved when the order was confirmed — so a complete delivery is
 * one click on *Deliver goods*. Lower a quantity for a short delivery, clear it for a line that did not go.
 * A row can never take more than what is open (the backend refuses it too: `OVER_DELIVERY`).
 */
export function DeliverForm({
  organizationId,
  orgSlug,
  timeZone,
  currency,
  order,
  lines,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  currency: string | null;
  order: { id: string; orderNo: string; customerName: string; locationCode: string };
  lines: DeliverableLine[];
}) {
  const router = useRouter();
  const form = useForm<DeliverFormValues>({
    resolver: zodResolver(deliverFormSchema(lines.map((line) => line.remaining))),
    defaultValues: deliverFormDefaults(lines, timeZone),
  });
  const rows = useWatch({ control: form.control, name: "lines" });
  const record = useRecordDelivery(organizationId);
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: (values) => record.mutateAsync(toRecordDeliveryRequest(values, order.id, timeZone)),
    fields: DELIVER_FORM_FIELDS,
    errorFields: DELIVER_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success("Goods delivered");
      router.push(orgPath(orgSlug, `/sales/deliveries/${saved.id}`));
    },
  });
  const { errors } = form.formState;
  const linesError = errors.lines?.message ?? errors.lines?.root?.message;
  const deliveringCount = (rows ?? []).filter((r) => Number(r.quantity) > 0).length;
  const orderPath = orgPath(orgSlug, `/sales/orders/${order.id}`);

  const fill = (mode: "all" | "none") =>
    lines.forEach((line, index) =>
      form.setValue(`lines.${index}.quantity`, mode === "all" ? trimDecimal(line.remaining) : "", {
        shouldDirty: true,
      }),
    );

  return (
    <form onSubmit={onSubmit} noValidate className="grid max-w-5xl gap-6">
      <FormError error={formError} messages={messages} />

      <section
        aria-labelledby="dlv-details"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-2"
      >
        <div className="sm:col-span-2">
          <h2 id="dlv-details" className="text-base font-semibold">
            Delivering against{" "}
            <Link href={orderPath} className="underline-offset-4 hover:underline">
              {order.orderNo}
            </Link>
          </h2>
          <p className="text-sm text-muted-foreground">
            For {order.customerName} · from {order.locationCode}
          </p>
        </div>
        <FormField label="Left on" required error={errors.occurredAt?.message}>
          {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
        </FormField>
        <FormField
          label="Memo"
          description="Optional — a vehicle, a driver, a challan number."
          error={errors.memo?.message}
        >
          {(field) => <Textarea {...field} rows={1} {...form.register("memo")} />}
        </FormField>
      </section>

      <section aria-labelledby="dlv-lines" className="rounded-lg border bg-card p-4">
        <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
          <h2 id="dlv-lines" className="text-base font-semibold">
            What is leaving
          </h2>
          <div className="flex gap-2">
            <Button type="button" variant="outline" size="sm" onClick={() => fill("all")}>
              Deliver everything open
            </Button>
            <Button type="button" variant="ghost" size="sm" onClick={() => fill("none")}>
              Clear quantities
            </Button>
          </div>
        </div>

        <div
          aria-hidden
          className="mb-1 hidden gap-3 px-1 text-xs font-medium text-muted-foreground md:grid md:grid-cols-[minmax(0,3fr)_6rem_6rem_6rem_8rem]"
        >
          <span>Product</span>
          <span className="text-right">Ordered</span>
          <span className="text-right">Delivered</span>
          <span className="text-right">Open</span>
          <span>Delivering now</span>
        </div>

        <ul className="grid gap-3">
          {lines.map((line, index) => (
            <li key={line.id}>
              <fieldset className="grid gap-3 rounded-md border p-3 md:grid-cols-[minmax(0,3fr)_6rem_6rem_6rem_8rem] md:items-start">
                <legend className="sr-only">{line.productName}</legend>
                <div>
                  <div className="font-medium">{line.productName}</div>
                  <div className="font-mono text-xs text-muted-foreground">{line.productCode}</div>
                </div>
                <Figure label="Ordered" value={formatQuantity(line.ordered, line.uomCode)} />
                <Figure label="Delivered" value={formatQuantity(line.delivered, line.uomCode)} />
                <Figure label="Open" value={formatQuantity(line.remaining, line.uomCode)} strong />
                <FormField
                  label="Delivering now"
                  labelClassName="md:sr-only"
                  error={errors.lines?.[index]?.quantity?.message}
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
              </fieldset>
            </li>
          ))}
        </ul>

        {linesError && (
          <p role="alert" className="mt-2 text-xs text-destructive">
            {linesError}
          </p>
        )}

        <p className="mt-4 text-right text-sm">
          <span className="text-muted-foreground">
            Delivering {deliveringCount} of {lines.length} lines, worth{" "}
          </span>
          <strong className="text-base">
            <MoneyText amount={deliveryValue(rows ?? [], lines)} currency={currency} />
          </strong>
        </p>
      </section>

      <FormActions
        align="start"
        submitLabel="Deliver goods"
        pending={record.isPending}
        cancelHref={orderPath}
      />
    </form>
  );
}

/** A read-only number: labelled on a phone, a plain column on a desktop. */
function Figure({ label, value, strong }: { label: string; value: string; strong?: boolean }) {
  return (
    <div className="flex items-baseline justify-between gap-2 text-sm md:block md:pt-1.5 md:text-right">
      <span className="text-muted-foreground md:sr-only">{label}</span>
      <span className={strong ? "font-semibold" : undefined}>{value}</span>
    </div>
  );
}
