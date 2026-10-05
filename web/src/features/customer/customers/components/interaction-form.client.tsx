"use client"; // interaction forms manage local input state, timezone conversion, validation and submission

import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { customersKeys } from "../keys";
import { INTERACTION_TYPE_LABELS, type CustomerInteractionRow } from "../mappers";
import { useCreateCustomerInteraction, useUpdateCustomerInteraction } from "../mutations";
import {
  CUSTOMER_INTERACTION_ERROR_FIELDS,
  CUSTOMER_INTERACTION_FORM_FIELDS,
  customerInteractionFormDefaults,
  customerInteractionFormSchema,
  type CustomerInteractionFormValues,
} from "../schemas";

export interface InteractionFormProps {
  organizationId: string;
  customerId: string;
  timeZone: string | null;
  initial?: CustomerInteractionRow | null;
  onDone?: () => void;
}

export function InteractionForm({
  organizationId,
  customerId,
  timeZone,
  initial,
  onDone,
}: InteractionFormProps) {
  const queryClient = useQueryClient();
  const form = useForm<CustomerInteractionFormValues>({
    resolver: zodResolver(customerInteractionFormSchema),
    defaultValues: customerInteractionFormDefaults(timeZone, initial),
  });

  const create = useCreateCustomerInteraction(organizationId, customerId, timeZone);
  const update = useUpdateCustomerInteraction(
    organizationId,
    customerId,
    initial ?? { id: "", version: 0 },
    timeZone,
  );
  const mutation = initial ? update : create;

  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: mutation.mutateAsync,
    fields: CUSTOMER_INTERACTION_FORM_FIELDS,
    errorFields: CUSTOMER_INTERACTION_ERROR_FIELDS,
    onSuccess: () => {
      toast.success(initial ? "Interaction saved" : "Interaction logged");
      onDone?.();
    },
  });
  const { errors } = form.formState;

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      {stale && (
        <StaleBanner
          what="this interaction"
          actionLabel="Close and show the latest"
          onAction={async () => {
            await queryClient.invalidateQueries({
              queryKey: customersKeys.interactions(organizationId, customerId),
            });
            onDone?.();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />

      <FormField label="Interaction type" required error={errors.interactionType?.message}>
        {(field) => (
          <Select {...field} autoFocus={!initial} {...form.register("interactionType")}>
            {Object.entries(INTERACTION_TYPE_LABELS).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
        )}
      </FormField>

      <FormField label="Date & time" required error={errors.occurredAt?.message}>
        {(field) => (
          <Input
            {...field}
            type="datetime-local"
            autoFocus={Boolean(initial)}
            {...form.register("occurredAt")}
          />
        )}
      </FormField>

      <FormField label="Notes" error={errors.notes?.message}>
        {(field) => (
          <Textarea
            {...field}
            rows={3}
            placeholder="Summary of what was discussed, agreed or needed…"
            {...form.register("notes")}
          />
        )}
      </FormField>

      <FormActions
        submitLabel={initial ? "Save" : "Log interaction"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}
