"use client"; // a dialog with a small form

import { zodResolver } from "@hookform/resolvers/zod";
import { PencilIcon } from "lucide-react";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormDialog } from "@/components/patterns/form-dialog.client";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { trimDecimal } from "@/domain/decimal";
import { usePriceSalesOrderLine } from "../mutations";
import { priceLineSchema, type PriceLineValues } from "../schemas";

/** Set or change the price of one line of a DRAFT order, in a small dialog. */
export function PriceLineButton({
  organizationId,
  orderId,
  line,
}: {
  organizationId: string;
  orderId: string;
  line: { id: string; lineNo: number; productName: string; unitPrice: string | null };
}) {
  return (
    <FormDialog
      trigger={
        <Button
          size="xs"
          variant={line.unitPrice ? "ghost" : "outline"}
          aria-label={`${line.unitPrice ? "Change price" : "Set price"} for line ${line.lineNo}`}
        >
          <PencilIcon data-icon="inline-start" />
          {line.unitPrice ? "Change" : "Set price"}
        </Button>
      }
      title={`Price for ${line.productName}`}
      description="The unit price for this line. Only a draft order can be priced."
    >
      {(close) => <PriceForm organizationId={organizationId} orderId={orderId} line={line} onDone={close} />}
    </FormDialog>
  );
}

function PriceForm({
  organizationId,
  orderId,
  line,
  onDone,
}: {
  organizationId: string;
  orderId: string;
  line: { id: string; lineNo: number; unitPrice: string | null };
  onDone: () => void;
}) {
  const form = useForm<PriceLineValues>({
    resolver: zodResolver(priceLineSchema),
    defaultValues: { unitPrice: line.unitPrice ? trimDecimal(line.unitPrice) : "" },
  });
  const price = usePriceSalesOrderLine(organizationId, orderId, line.id);
  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: (values) => price.mutateAsync(values.unitPrice.trim()),
    fields: ["unitPrice"],
    onSuccess: () => {
      toast.success(`Line ${line.lineNo} priced`);
      onDone();
    },
  });
  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      <FormError error={formError} messages={messages} />
      <FormField label="Unit price" required error={form.formState.errors.unitPrice?.message}>
        {(field) => <Input {...field} autoFocus inputMode="decimal" {...form.register("unitPrice")} />}
      </FormField>
      <FormActions submitLabel="Save price" pending={price.isPending} onCancel={onDone} />
    </form>
  );
}
