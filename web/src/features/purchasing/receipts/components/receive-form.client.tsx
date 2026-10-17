"use client"; // form state, quick-fill buttons, live total and submit

import { zodResolver } from "@hookform/resolvers/zod";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { LocationOptions, soleChoiceId, type LocationChoice } from "@/components/patterns/location-options";
import { MoneyText } from "@/components/patterns/money-text";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { trimDecimal } from "@/domain/decimal";
import { formatQuantity } from "@/domain/quantity";
import { orgPath } from "@/lib/url/org-path";
import type { ReceivableLine } from "../mappers";
import { useCreateGoodsReceipt } from "../mutations";
import {
  RECEIVE_ERROR_FIELDS,
  RECEIVE_FORM_FIELDS,
  receiveFormDefaults,
  receiveFormSchema,
  receiveFormTotal,
  toReceiveGoodsRequest,
  type ReceiveFormValues,
} from "../schemas";

/**
 * Receive goods against an approved order. Every line that still has something open is pre-filled with
 * exactly that quantity at the order's cost, so the common case — the whole delivery arrived — is one
 * click on *Receive goods*. Lower a quantity for a short delivery, clear it for a line that did not come.
 * A row can never take more than what is open (the backend refuses it too: `OVER_RECEIPT`).
 */
export function ReceiveForm({
  organizationId,
  orgSlug,
  timeZone,
  currency,
  order,
  lines,
  places,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  currency: string | null;
  order: { id: string; poNo: string; supplierName: string };
  lines: ReceivableLine[];
  /** The places the person may receive at, already narrowed by the page (two keys: permitted, and able or disabled-with-reason). */
  places: LocationChoice[];
}) {
  const router = useRouter();
  const form = useForm<ReceiveFormValues>({
    resolver: zodResolver(receiveFormSchema(lines.map((line) => line.remaining))),
    defaultValues: receiveFormDefaults(lines, soleChoiceId(places), timeZone),
  });
  const rows = useWatch({ control: form.control, name: "lines" });
  const create = useCreateGoodsReceipt(organizationId);
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: (values) => create.mutateAsync(toReceiveGoodsRequest(values, order.id, timeZone, lines)),
    fields: RECEIVE_FORM_FIELDS,
    errorFields: RECEIVE_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success("Goods received");
      router.push(orgPath(orgSlug, `/purchasing/receipts/${saved.id}`));
    },
  });
  const { errors } = form.formState;
  const linesError = errors.lines?.message ?? errors.lines?.root?.message;
  const receivingCount = (rows ?? []).filter((r) => Number(r.quantity) > 0).length;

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
        aria-labelledby="rcv-details"
        className="grid gap-4 rounded-lg border bg-card p-4 sm:grid-cols-2"
      >
        <div className="sm:col-span-2">
          <h2 id="rcv-details" className="text-base font-semibold">
            Receiving against{" "}
            <Link
              href={orgPath(orgSlug, `/purchasing/orders/${order.id}`)}
              className="underline-offset-4 hover:underline"
            >
              {order.poNo}
            </Link>
          </h2>
          <p className="text-sm text-muted-foreground">From {order.supplierName}</p>
        </div>
        <FormField label="Receive into" required error={errors.locationId?.message}>
          {(field) => (
            <Select {...field} {...form.register("locationId")}>
              {places.length !== 1 && <option value="">Choose a place…</option>}
              <LocationOptions choices={places} />
            </Select>
          )}
        </FormField>
        <FormField label="Arrived on" required error={errors.occurredAt?.message}>
          {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
        </FormField>
        <FormField
          label="Memo"
          description="Optional — a delivery note number, who received it."
          error={errors.memo?.message}
          className="grid gap-1.5 sm:col-span-2"
        >
          {(field) => <Textarea {...field} rows={1} {...form.register("memo")} />}
        </FormField>
      </section>

      <section aria-labelledby="rcv-lines" className="rounded-lg border bg-card p-4">
        <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
          <h2 id="rcv-lines" className="text-base font-semibold">
            What arrived
          </h2>
          <div className="flex gap-2">
            <Button type="button" variant="outline" size="sm" onClick={() => fill("all")}>
              Receive everything open
            </Button>
            <Button type="button" variant="ghost" size="sm" onClick={() => fill("none")}>
              Clear quantities
            </Button>
          </div>
        </div>

        <div
          aria-hidden
          className="mb-1 hidden gap-3 px-1 text-xs font-medium text-muted-foreground md:grid md:grid-cols-[minmax(0,3fr)_5rem_5rem_5rem_8rem_7rem]"
        >
          <span>Product</span>
          <span className="text-right">Ordered</span>
          <span className="text-right">Received</span>
          <span className="text-right">Open</span>
          <span>Receiving now</span>
          <span>Unit cost</span>
        </div>

        <ul className="grid gap-3">
          {lines.map((line, index) => {
            const rowErrors = errors.lines?.[index];
            return (
              <li key={line.id}>
                <fieldset className="grid gap-3 rounded-md border p-3 md:grid-cols-[minmax(0,3fr)_5rem_5rem_5rem_8rem_7rem] md:items-start">
                  <legend className="sr-only">{line.productName}</legend>
                  <div>
                    <div className="font-medium">{line.productName}</div>
                    <div className="font-mono text-xs text-muted-foreground">{line.productCode}</div>
                  </div>
                  <Figure label="Ordered" value={formatQuantity(line.ordered, line.uomCode)} />
                  <Figure label="Received" value={formatQuantity(line.received, line.uomCode)} />
                  <Figure label="Open" value={formatQuantity(line.remaining, line.uomCode)} strong />
                  <FormField
                    label="Receiving now"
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

                  {line.batchTracked && (
                    <div className="grid gap-3 sm:grid-cols-3 md:col-span-6">
                      <FormField
                        label="Batch number"
                        description="Leave empty for an automatic LOT number."
                        error={rowErrors?.batchNo?.message}
                      >
                        {(field) => <Input {...field} {...form.register(`lines.${index}.batchNo`)} />}
                      </FormField>
                      <FormField label="Manufactured on" error={rowErrors?.manufacturedOn?.message}>
                        {(field) => (
                          <Input {...field} type="date" {...form.register(`lines.${index}.manufacturedOn`)} />
                        )}
                      </FormField>
                      <FormField label="Expires on" error={rowErrors?.expiresOn?.message}>
                        {(field) => (
                          <Input {...field} type="date" {...form.register(`lines.${index}.expiresOn`)} />
                        )}
                      </FormField>
                    </div>
                  )}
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
          <span className="text-muted-foreground">
            Receiving {receivingCount} of {lines.length} lines, worth{" "}
          </span>
          <strong className="text-base">
            <MoneyText amount={receiveFormTotal(rows ?? [])} currency={currency} />
          </strong>
        </p>
      </section>

      <FormActions
        align="start"
        submitLabel="Receive goods"
        pending={create.isPending}
        cancelHref={orgPath(orgSlug, `/purchasing/orders/${order.id}`)}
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
