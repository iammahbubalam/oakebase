"use client"; // batch form manages local input state, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { CodeInput } from "@/components/patterns/code-input";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Input } from "@/components/ui/input";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { useCreateBatch } from "../mutations";
import {
  BATCH_ERROR_FIELDS,
  BATCH_FORM_FIELDS,
  batchFormDefaults,
  batchFormSchema,
  type BatchFormValues,
} from "../schemas";

export interface BatchFormProps {
  organizationId: string;
  productId: string;
  onDone?: () => void;
}

export function BatchForm({ organizationId, productId, onDone }: BatchFormProps) {
  const form = useForm<BatchFormValues>({
    resolver: zodResolver(batchFormSchema),
    defaultValues: batchFormDefaults(),
  });

  const create = useCreateBatch(organizationId, productId);

  const { onSubmit, formError, messages } = useSubmitForm({
    form,
    submit: create.mutateAsync,
    fields: BATCH_FORM_FIELDS,
    errorFields: BATCH_ERROR_FIELDS,
    onSuccess: () => {
      toast.success("Batch created");
      onDone?.();
    },
  });

  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      <FormError error={formError} messages={messages} />

      <FormField label="Batch number" required error={errors.batchNo?.message}>
        {(field) => <CodeInput {...field} autoFocus {...form.register("batchNo")} />}
      </FormField>

      <FormField label="Manufacture date" error={errors.manufacturedOn?.message}>
        {(field) => <Input {...field} type="date" {...form.register("manufacturedOn")} />}
      </FormField>

      <FormField label="Expiry date" error={errors.expiresOn?.message}>
        {(field) => <Input {...field} type="date" {...form.register("expiresOn")} />}
      </FormField>

      <FormActions submitLabel="Create batch" pending={create.isPending} onCancel={onDone} />
    </form>
  );
}
