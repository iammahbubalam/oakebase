"use client"; // form state and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { formatQuantity } from "@/domain/quantity";
import { useReceiveTransfer } from "../mutations";
import type { StockTransfer, TransferLine } from "../mappers";
import {
  RECEIVE_ERROR_FIELDS,
  RECEIVE_FORM_FIELDS,
  receiveFormDefaults,
  receiveFormSchema,
  type ReceiveFormValues,
} from "../schemas";

/**
 * The receiving place counts what arrived. Every line starts at what was sent, so a full delivery is one click;
 * type less where something is missing — the difference is written off as lost in transit.
 */
export function ReceiveForm({
  organizationId,
  timeZone,
  transfer,
  lines,
}: {
  organizationId: string;
  timeZone: string | null;
  transfer: StockTransfer;
  /** The lines that were actually sent. */
  lines: TransferLine[];
}) {
  const form = useForm<ReceiveFormValues>({
    resolver: zodResolver(receiveFormSchema(lines.map((line) => line.dispatchedQuantity ?? "0"))),
    defaultValues: receiveFormDefaults(lines, timeZone),
  });
  const receive = useReceiveTransfer(organizationId, transfer.id, timeZone);
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: receive.mutateAsync,
    fields: RECEIVE_FORM_FIELDS,
    errorFields: RECEIVE_ERROR_FIELDS,
    onSuccess: () => toast.success(`${transfer.transferNo} received`),
  });
  const { errors } = form.formState;
  const linesError = errors.lines?.message ?? errors.lines?.root?.message;

  return (
    <form onSubmit={onSubmit} noValidate className="mt-6 grid max-w-4xl gap-4 rounded-lg border bg-card p-4">
      <h2 className="text-base font-semibold">Count what arrived</h2>
      <FormError error={formError} messages={messages} />
      <FormField label="Arrived on" required error={errors.occurredAt?.message}>
        {(field) => (
          <Input {...field} type="datetime-local" className="max-w-xs" {...form.register("occurredAt")} />
        )}
      </FormField>
      <ul className="grid gap-3">
        {lines.map((line, index) => (
          <li key={line.lineNo}>
            <fieldset className="grid gap-3 rounded-md border p-3 md:grid-cols-[minmax(0,3fr)_6rem_8rem] md:items-start">
              <legend className="sr-only">{line.productName}</legend>
              <div>
                <div className="font-medium">{line.productName}</div>
                <div className="font-mono text-xs text-muted-foreground">{line.productCode}</div>
              </div>
              <div className="text-sm md:pt-1.5 md:text-right">
                <span className="text-muted-foreground md:sr-only">Sent </span>
                {formatQuantity(line.dispatchedQuantity ?? "0")}
              </div>
              <FormField
                label="Arrived"
                labelClassName="md:sr-only"
                error={errors.lines?.[index]?.quantity?.message}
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
        <p role="alert" className="text-xs text-destructive">
          {linesError}
        </p>
      )}
      <FormActions align="start" submitLabel="Confirm received" pending={receive.isPending} />
    </form>
  );
}
