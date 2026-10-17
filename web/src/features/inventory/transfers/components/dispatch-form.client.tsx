"use client"; // form state and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import { useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { formatQuantity } from "@/domain/quantity";
import { batchesKeys } from "../../batches/keys";
import { fetchBatchesPage } from "../../batches/queries";
import { useDispatchTransfer } from "../mutations";
import type { StockTransfer } from "../mappers";
import {
  DISPATCH_ERROR_FIELDS,
  DISPATCH_FORM_FIELDS,
  dispatchFormDefaults,
  dispatchFormSchema,
  type DispatchFormValues,
} from "../schemas";

/**
 * The sending place puts what it really has on the road: every asked-for line starts at the asked quantity; lower it
 * for a short send, clear it to send none of that line. A batch-tracked product needs the batch it leaves from.
 */
export function DispatchForm({
  organizationId,
  timeZone,
  transfer,
  batchTracked,
}: {
  organizationId: string;
  timeZone: string | null;
  transfer: StockTransfer;
  batchTracked: ReadonlySet<string>;
}) {
  const form = useForm<DispatchFormValues>({
    resolver: zodResolver(dispatchFormSchema(transfer.lines.map((line) => line.requestedQuantity))),
    defaultValues: dispatchFormDefaults(transfer.lines, timeZone),
  });
  const send = useDispatchTransfer(organizationId, transfer.id, timeZone);
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: send.mutateAsync,
    fields: DISPATCH_FORM_FIELDS,
    errorFields: DISPATCH_ERROR_FIELDS,
    onSuccess: () => toast.success(`${transfer.transferNo} sent`),
  });
  const { errors } = form.formState;
  const linesError = errors.lines?.message ?? errors.lines?.root?.message;

  return (
    <form onSubmit={onSubmit} noValidate className="mt-6 grid max-w-4xl gap-4 rounded-lg border bg-card p-4">
      <h2 className="text-base font-semibold">Send the stock</h2>
      <FormError error={formError} messages={messages} />
      <FormField label="Left on" required error={errors.occurredAt?.message}>
        {(field) => (
          <Input {...field} type="datetime-local" className="max-w-xs" {...form.register("occurredAt")} />
        )}
      </FormField>
      <ul className="grid gap-3">
        {transfer.lines.map((line, index) => (
          <li key={line.lineNo}>
            <fieldset className="grid gap-3 rounded-md border p-3 md:grid-cols-[minmax(0,3fr)_6rem_8rem_12rem] md:items-start">
              <legend className="sr-only">{line.productName}</legend>
              <div>
                <div className="font-medium">{line.productName}</div>
                <div className="font-mono text-xs text-muted-foreground">{line.productCode}</div>
              </div>
              <div className="text-sm md:pt-1.5 md:text-right">
                <span className="text-muted-foreground md:sr-only">Asked </span>
                {formatQuantity(line.requestedQuantity)}
              </div>
              <FormField
                label="Sending now"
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
              {batchTracked.has(line.productId) ? (
                <BatchChoice
                  organizationId={organizationId}
                  productId={line.productId}
                  index={index}
                  form={form}
                />
              ) : (
                <span />
              )}
            </fieldset>
          </li>
        ))}
      </ul>
      {linesError && (
        <p role="alert" className="text-xs text-destructive">
          {linesError}
        </p>
      )}
      <FormActions align="start" submitLabel="Send stock" pending={send.isPending} />
    </form>
  );
}

function BatchChoice({
  organizationId,
  productId,
  index,
  form,
}: {
  organizationId: string;
  productId: string;
  index: number;
  form: ReturnType<typeof useForm<DispatchFormValues>>;
}) {
  const { data } = useQuery({
    queryKey: batchesKeys.options(organizationId, productId),
    queryFn: () => fetchBatchesPage(productId, false)(undefined, 100),
  });
  const value = useWatch({ control: form.control, name: `lines.${index}.batchId` });
  return (
    <FormField label="Batch" labelClassName="md:sr-only">
      {(field) => (
        <Select {...field} value={value} {...form.register(`lines.${index}.batchId`)}>
          <option value="">Choose a batch…</option>
          {(data?.items ?? []).map((b) => (
            <option key={b.id} value={b.id}>
              {b.batchNo}
              {b.expiresOn ? ` (expires ${b.expiresOn})` : ""}
            </option>
          ))}
        </Select>
      )}
    </FormField>
  );
}
